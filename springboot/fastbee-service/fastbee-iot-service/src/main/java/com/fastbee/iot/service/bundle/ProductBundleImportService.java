package com.fastbee.iot.service.bundle;

import com.fastbee.common.core.domain.entity.SysUser;
import com.fastbee.common.core.domain.model.LoginUser;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.core.redis.RedisKeyBuilder;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.iot.domain.Category;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.domain.DeviceUser;
import com.fastbee.iot.domain.Product;
import com.fastbee.iot.domain.ThingsModel;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.mapper.DeviceUserMapper;
import com.fastbee.iot.mapper.ProductBundleMapper;
import com.fastbee.iot.security.IotCredentialAccess;
import com.fastbee.iot.service.IProductService;
import com.fastbee.iot.service.IThingsModelService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.fastbee.iot.service.bundle.ProductBundle.require;
import static com.fastbee.iot.service.bundle.ProductBundleParser.key;

@Service
public class ProductBundleImportService {
    private static final Logger LOG = LoggerFactory.getLogger(ProductBundleImportService.class);
    private final ProductBundleMapper mapper;
    private final IProductService products;
    private final IThingsModelService thingsModels;
    private final DeviceMapper devices;
    private final DeviceUserMapper owners;
    private final RedisCache cache;

    public ProductBundleImportService(ProductBundleMapper mapper, IProductService products, IThingsModelService thingsModels,
                                      DeviceMapper devices, DeviceUserMapper owners, RedisCache cache) {
        this.mapper = mapper;
        this.products = products;
        this.thingsModels = thingsModels;
        this.devices = devices;
        this.owners = owners;
        this.cache = cache;
    }

    public record FieldError(String path, String code, String message) {}
    public record Result(boolean dryRun, boolean valid, Long productId, int productCount, int thingsModelCount,
                         int deviceCount, boolean requiresPublish, List<FieldError> errors) {}

    @Transactional(rollbackFor = Exception.class)
    public Result importBundle(MultipartFile file, boolean dryRun, Long targetProductId, LoginUser login) {
        ProductBundle bundle = ProductBundleParser.parse(file, targetProductId);
        boolean create = bundle.product() != null;
        boolean models = !bundle.models().isEmpty();
        // 与产品、物模型、设备各自的新增接口同权。组合文件必须同时满足所有相关权限。
        require(login != null && login.getUser() != null && login.getUser().getUserId() != null
                && login.getPermissions() != null, "file", "denied");
        if (create) {
            require(SecurityUtils.hasPermi(login.getPermissions(), "iot:product:add"), "product", "denied");
        }
        if (models || !bundle.devices().isEmpty()) {
            require(SecurityUtils.hasPermi(login.getPermissions(), "iot:device:add"),
                    models ? "thingsModels" : "devices", "denied");
        }
        SysUser user = login.getUser();
        Product product = resolve(bundle, user, !dryRun);
        if (!create && models) {
            // 开源版手动新建时可能保留表单初始值 0，下架后的未发布状态为 1。
            Integer status = product.getStatus();
            require(status != null && (status == 0 || status == 1), "targetProductId", "published");
            for (ThingsModel existing : mapper.models(product.getProductId(), !dryRun)) {
                ProductBundleSpecs.checkExisting(existing, bundle.identifiers());
            }
        }
        checkDevices(bundle.devices(), user, product, !dryRun);
        if (!dryRun) {
            if (create) {
                product.setCreateBy(user.getUserName());
                product = products.insertProduct(product);
                require(product != null && product.getProductId() != null && product.getProductId() > 0, "product", "write");
            }
            Date now = new Date();
            if (models) {
                insertModels(bundle.models(), user, product, now);
                require(thingsModels.updateProductModelSnapshot(product.getProductId()), "thingsModels", "write");
            }
            if (!bundle.devices().isEmpty()) {
                insertDevices(bundle.devices(), user, product, now);
            }
            invalidateAfterCommit(product.getProductId(), bundle);
        }
        return new Result(dryRun, true, product.getProductId(), create ? 1 : 0, bundle.models().size(),
                bundle.devices().size(), create || models, List.of());
    }

    private Product resolve(ProductBundle bundle, SysUser user, boolean lock) {
        Product product = bundle.product();
        if (product == null) {
            Product current = mapper.target(bundle.targetId(), lock);
            require(current != null && "0".equals(current.getDelFlag()) && current.getTenantId() != null
                    && current.getTenantId() > 0 && IotCredentialAccess.canManageProduct(user, current),
                    "targetProductId", "access");
            return current;
        }
        Category category = mapper.category(product.getCategoryId(), IotCredentialAccess.managedTenantId(user), lock);
        require(category != null, "product.categoryId", "category");
        product.setCategoryId(category.getCategoryId());
        product.setCategoryName(category.getCategoryName());
        if (!(product.getDeviceType() == 3 && "GB28181".equals(product.getProtocolCode()))) {
            String protocol = mapper.protocol(product.getProtocolCode(), lock);
            require(protocol != null, "product.protocolCode", "protocol");
            product.setProtocolCode(protocol);
        }
        return product;
    }

    private void checkDevices(List<Device> items, SysUser user, Product product, boolean lock) {
        if (items.isEmpty()) {
            return;
        }
        boolean video = Integer.valueOf(3).equals(product.getDeviceType());
        require(!video || IotCredentialAccess.canUsePublishedVideo(user, product), "devices", "video");
        List<String> serials = items.stream().map(Device::getSerialNumber).toList();
        Set<String> existing = mapper.existingSerials(serials).stream()
                .map(ProductBundleParser::key).collect(Collectors.toSet());
        Map<String, List<DeviceMapper.SipBinding>> bindings = mapper.bindings(serials, lock).stream()
                .collect(Collectors.groupingBy(row -> key(row.deviceSipId())));
        // MySQL 排序规则还可能匹配带重音或尾空格的历史编号。不能因 Java 字符串不相等而跳过冲突。
        Set<String> requested = serials.stream().map(ProductBundleParser::key).collect(Collectors.toSet());
        require(requested.containsAll(existing), "devices", "duplicate");
        require(requested.containsAll(bindings.keySet()), "devices", "binding");
        for (int i = 0; i < items.size(); i++) {
            String path = "devices[" + i + "].serialNumber";
            String serial = serials.get(i);
            require(!existing.contains(key(serial)), path, "duplicate");
            require(!video || serial.matches("[0-9]{20}"), path, "videoSerial");
            // 通道预留不能被普通设备占用。视频设备严格匹配原产品、租户及所有者。
            Set<String> channels = new HashSet<>();
            for (DeviceMapper.SipBinding row : bindings.getOrDefault(key(serial), List.of())) {
                require(video && row.id() != null && row.id() > 0 && "0".equals(row.delFlag())
                        && serial.equals(row.deviceSipId()) && row.channelSipId() != null
                        && !row.channelSipId().isBlank() && channels.add(row.channelSipId())
                        && product.getProductId().equals(row.productId()) && product.getTenantId().equals(row.tenantId())
                        && user.getUserId().equals(row.userId()), path, "binding");
            }
        }
    }

    private void insertModels(List<ThingsModel> models, SysUser user, Product product, Date now) {
        int order = models.size();
        for (ThingsModel model : models) {
            model.setProductId(product.getProductId());
            model.setProductName(product.getProductName());
            model.setTenantId(product.getTenantId());
            model.setTenantName(product.getTenantName());
            model.setModelOrder(order--);
            model.setCreateBy(user.getUserName());
            model.setCreateTime(now);
        }
        require(mapper.insertModels(models) == models.size(), "thingsModels", "write");
    }

    private void insertDevices(List<Device> items, SysUser user, Product product, Date now) {
        List<DeviceUser> relations = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            String path = "devices[" + i + "]";
            Device device = items.get(i);
            device.setProductId(product.getProductId());
            device.setProductName(product.getProductName());
            device.setTenantId(product.getTenantId());
            device.setTenantName(product.getTenantName());
            device.setUserId(user.getUserId());
            device.setUserName(user.getUserName());
            device.setFirmwareVersion(BigDecimal.ONE);
            device.setRssi(0);
            device.setStatus(1);
            device.setIsShadow(1);
            device.setImgUrl(product.getImgUrl());
            device.setDelFlag("0");
            device.setCreateTime(now);
            device.setCreateBy(user.getUserName());
            try {
                require(devices.insertDevice(device) == 1 && device.getDeviceId() != null && device.getDeviceId() > 0,
                        path, "write");
            } catch (DuplicateKeyException conflict) {
                throw new ProductBundle.Invalid(path + ".serialNumber", "duplicate");
            }

            DeviceUser owner = new DeviceUser();
            owner.setDeviceId(device.getDeviceId());
            owner.setDeviceName(device.getDeviceName());
            owner.setUserId(user.getUserId());
            owner.setUserName(user.getUserName());
            owner.setTenantId(product.getTenantId());
            owner.setTenantName(product.getTenantName());
            owner.setPhonenumber(user.getPhonenumber());
            owner.setIsOwner(1);
            owner.setCreateTime(now);
            relations.add(owner);
        }
        require(owners.insertDeviceUserList(relations) == items.size(), "devices", "write");
    }

    // 批量登记不触发单台设备的定位、上线或发布动作。事务提交后再失效缓存，由原读取链按需重建。
    private void invalidateAfterCommit(Long productId, ProductBundle bundle) {
        List<String> keys = new ArrayList<>();
        if (!bundle.models().isEmpty()) {
            keys.add(RedisKeyBuilder.buildTSLCacheKey(productId));
        }
        for (Device item : bundle.devices()) {
            keys.add(RedisKeyBuilder.buildTSLVCacheKey(productId, item.getSerialNumber()));
        }
        if (!keys.isEmpty()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        cache.deleteObject(keys);
                    } catch (RuntimeException ex) {
                        LOG.warn("联合导入已提交，产品 {} 缓存失效失败，请检查 Redis", productId);
                    }
                }
            });
        }
    }
}
