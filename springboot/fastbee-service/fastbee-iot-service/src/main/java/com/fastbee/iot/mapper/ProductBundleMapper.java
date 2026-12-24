package com.fastbee.iot.mapper;

import com.fastbee.iot.domain.Category;
import com.fastbee.iot.domain.Product;
import com.fastbee.iot.domain.ThingsModel;
import org.apache.ibatis.annotations.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductBundleMapper {
    Category category(@Param("id") Long id, @Param("tenantId") Long tenantId, @Param("lock") boolean lock);

    String protocol(@Param("code") String code, @Param("lock") boolean lock);

    Product target(@Param("id") Long id, @Param("lock") boolean lock);

    List<ThingsModel> models(@Param("id") Long id, @Param("lock") boolean lock);

    List<String> existingSerials(@Param("serials") List<String> serials);

    List<DeviceMapper.SipBinding> bindings(@Param("serials") List<String> serials, @Param("lock") boolean lock);

    int insertModels(@Param("models") List<ThingsModel> models);
}
