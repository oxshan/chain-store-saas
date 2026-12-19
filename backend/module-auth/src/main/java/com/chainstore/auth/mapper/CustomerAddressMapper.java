package com.chainstore.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.chainstore.auth.model.CustomerAddress;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CustomerAddressMapper extends BaseMapper<CustomerAddress> {

    CustomerAddress selectOwnedAddress(@Param("customerId") long customerId, @Param("addressId") long addressId);

    List<CustomerAddress> selectByCustomerId(@Param("customerId") long customerId);

    long countByCustomerId(@Param("customerId") long customerId);

    CustomerAddress selectByIdAndCustomerId(@Param("id") long id, @Param("customerId") long customerId);

    int clearDefault(@Param("customerId") long customerId,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int updateOwned(@Param("id") long id,
            @Param("customerId") long customerId,
            @Param("receiverName") String receiverName,
            @Param("receiverPhone") String receiverPhone,
            @Param("provinceCode") String provinceCode,
            @Param("cityCode") String cityCode,
            @Param("districtCode") String districtCode,
            @Param("detail") String detail,
            @Param("isDefault") boolean isDefault,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int markDefault(@Param("id") long id,
            @Param("customerId") long customerId,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);

    int softDeleteOwned(@Param("id") long id,
            @Param("customerId") long customerId,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("updatedBy") Long updatedBy);
}
