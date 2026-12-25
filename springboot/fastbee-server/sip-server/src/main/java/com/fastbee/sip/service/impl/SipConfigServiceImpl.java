package com.fastbee.sip.service.impl;

import com.fastbee.common.constant.FastBeeConstant;
import com.fastbee.common.core.redis.RedisCache;
import com.fastbee.common.exception.ServiceException;
import com.fastbee.common.utils.DateUtils;
import com.fastbee.common.utils.MessageUtils;
import com.fastbee.common.utils.SecurityUtils;
import com.fastbee.iot.domain.Device;
import com.fastbee.iot.mapper.DeviceMapper;
import com.fastbee.iot.security.IotCredentialAccess;
import com.fastbee.sip.conf.SysSipConfig;
import com.fastbee.sip.domain.SipConfig;
import com.fastbee.sip.mapper.SipConfigMapper;
import com.fastbee.sip.mapper.SipDeviceChannelMapper;
import com.fastbee.sip.service.ISipConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

/**
 * sip系统配置Service业务层处理
 *
 * @author zhuangpeng.li
 * @date 2022-11-30
 */
@Service
public class SipConfigServiceImpl implements ISipConfigService {
    @Autowired
    private SipConfigMapper sipConfigMapper;

    @Autowired
    private SipDeviceChannelMapper sipDeviceChannelMapper;

    @Autowired
    private DeviceMapper deviceMapper;

    @Autowired
    private SysSipConfig sysSipConfig;

    @Autowired
    private RedisCache redisCache;

    @Override
    public void updateDefaultSipConfig(SipConfig sipConfig) {
        SysSipConfig defConfig = new SysSipConfig();
        defConfig.setEnabled(sipConfig.getEnabled()==1);
        defConfig.setIp(sipConfig.getIp());
        defConfig.setPort(sipConfig.getPort());
        defConfig.setDomain(sipConfig.getDomain());
        defConfig.setId(sipConfig.getServerSipid());
        defConfig.setPassword(sipConfig.getPassword());
        redisCache.setCacheObject(FastBeeConstant.REDIS.DEFAULT_SIP_CONFIG, defConfig);
    }

    @Override
    public SipConfig GetDefaultSipConfig() {
        Object temp = redisCache.getCacheObject(FastBeeConstant.REDIS.DEFAULT_SIP_CONFIG);
        SipConfig sipConfig = new SipConfig();
        if (temp == null) {
            SysSipConfig defConfig = new SysSipConfig();
            defConfig.setEnabled(sysSipConfig.isEnabled());
            defConfig.setIp(sysSipConfig.getIp());
            defConfig.setPort(sysSipConfig.getPort());
            defConfig.setDomain(sysSipConfig.getDomain());
            defConfig.setId(sysSipConfig.getId());
            defConfig.setPassword(sysSipConfig.getPassword());
            redisCache.setCacheObject(FastBeeConstant.REDIS.DEFAULT_SIP_CONFIG, defConfig);
            sipConfig.setEnabled(sysSipConfig.isEnabled() ? 1 : 0);
            sipConfig.setIp(sysSipConfig.getIp());
            sipConfig.setPort(sysSipConfig.getPort());
            sipConfig.setDomain(sysSipConfig.getDomain());
            sipConfig.setServerSipid(sysSipConfig.getId());
            sipConfig.setPassword(sysSipConfig.getPassword());
        } else if (temp instanceof SipConfig){
            sipConfig = (SipConfig) temp;
            updateDefaultSipConfig((SipConfig) temp);
        } else if (temp instanceof SysSipConfig){
            SysSipConfig temp2 = (SysSipConfig) temp;
            sipConfig.setEnabled(temp2.isEnabled() ? 1 : 0);
            sipConfig.setIp(temp2.getIp());
            sipConfig.setPort(temp2.getPort());
            sipConfig.setDomain(temp2.getDomain());
            sipConfig.setServerSipid(temp2.getId());
            sipConfig.setPassword(temp2.getPassword());
        }
        return sipConfig;
    }

    /** 历史冲突不能任选一行作为管理端或终端鉴权的配置。 */
    @Override
    public SipConfig selectSipConfigByProductId(Long productId) {
        List<SipConfig> rows = sipConfigMapper.selectProductConfigs(productId);
        if (rows.size() > 1) {
            throw new ServiceException(MessageUtils.message("sip.config.conflict"));
        }
        return rows.isEmpty() ? null : rows.get(0);
    }


    @Override
    public SipConfig selectSipConfigBydeviceSipId(String deviceSipId) {
        Device device = deviceMapper.selectDeviceBySerialNumber(deviceSipId);
        if (device != null) {
            return selectSipConfigByProductId(device.getProductId());
        } else {
            return this.GetDefaultSipConfig();
        }
    }

    /**
     * 新增sip系统配置
     *
     * @param sipConfig sip系统配置
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int insertSipConfig(SipConfig sipConfig) {
        return saveProductConfig(sipConfig, false);
    }

    /**
     * 修改sip系统配置
     *
     * @param sipConfig sip系统配置
     * @return 结果
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public int updateSipConfig(SipConfig sipConfig) {
        return saveProductConfig(sipConfig, true);
    }

    private int saveProductConfig(SipConfig input, boolean editing) {
        if (input == null || editing && input.getId() == null) {
            throw new ServiceException(MessageUtils.message("operate.fail"));
        }
        // 兼容仅带配置主键的局部编辑，不允许借编辑把另一产品的配置移入本产品。
        Long productId = input.getProductId();
        if (editing && productId == null) {
            productId = sipConfigMapper.selectConfigProductId(input.getId());
        }
        // 产品行在首次保存配置时也存在。并发创建必须先锁同一行，再判断是否已有配置。
        var product = productId == null ? null : sipDeviceChannelMapper.lockVideoProduct(productId);
        if (product == null || !Integer.valueOf(3).equals(product.getDeviceType())
                || "2".equals(product.getDelFlag())
                || !IotCredentialAccess.canManageProduct(SecurityUtils.getLoginUser().getUser(), product)) {
            throw new ServiceException(MessageUtils.message("operate.fail"));
        }
        SipConfig existing = selectSipConfigByProductId(productId);
        if (editing ? existing == null || !input.getId().equals(existing.getId()) : existing != null) {
            throw new ServiceException(MessageUtils.message("sip.config.conflict"));
        }
        input.setProductId(productId);
        input.setProductName(product.getProductName());
        if (editing) {
            input.setUpdateTime(DateUtils.getNowDate());
        } else {
            input.setCreateTime(DateUtils.getNowDate());
        }
        boolean makeDefault = Integer.valueOf(1).equals(input.getIsdefault());
        if (makeDefault) {
            sipConfigMapper.resetDefaultSipConfig();
        }
        int rows = editing ? sipConfigMapper.updateSipConfig(input) : sipConfigMapper.insertSipConfig(input);
        if (rows != 1) {
            throw new ServiceException(MessageUtils.message("operate.fail"));
        }
        if (makeDefault) {
            // 回滚时保留原默认配置。局部编辑从库内取齐字段，再更新缓存。
            SipConfig saved = selectSipConfigByProductId(productId);
            if (saved == null || saved.getEnabled() == null) {
                throw new ServiceException(MessageUtils.message("operate.fail"));
            }
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    updateDefaultSipConfig(saved);
                }
            });
        }
        return rows;
    }

    @Override
    public void syncSipConfig(SysSipConfig sipConfig) {
        List<SipConfig> list = sipConfigMapper.selectSipConfigList(new SipConfig());
        for (SipConfig config : list) {
            config.setIp(sipConfig.getIp());
            config.setPort(sipConfig.getPort());
            sipConfigMapper.updateSipConfig(config);
        }
        GetDefaultSipConfig();
    }

    /**
     * 批量删除sip系统配置
     *
     * @param ids 需要删除的sip系统配置主键
     * @return 结果
     */
    @Override
    public int deleteSipConfigByIds(Long[] ids) {
        return sipConfigMapper.deleteSipConfigByIds(ids);
    }

    @Override
    public int deleteSipConfigByProductIds(Long[] productIds) {
        return sipConfigMapper.deleteSipConfigByProductId(productIds);
    }
}
