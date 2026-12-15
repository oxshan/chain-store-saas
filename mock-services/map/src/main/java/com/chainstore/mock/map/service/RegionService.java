package com.chainstore.mock.map.service;

import com.chainstore.mock.map.bo.AddressMatchBO;
import com.chainstore.mock.map.bo.RegionPathBO;
import com.chainstore.mock.map.model.RegionCenter;
import java.util.List;
import java.util.Optional;

/** 省市区中心点：查询、地址识别、按坐标找区县。数据只由迁移脚本写入，首次使用时整表读进内存。 */
public interface RegionService {

    Optional<RegionCenter> find(String adcode);

    /** 区划所在的省 / 市 / 区县。 */
    RegionPathBO path(RegionCenter region);

    /** 全部区划，按编码升序。 */
    List<RegionCenter> all();

    /** 解析 city 参数：adcode、中文名（可省略"省 / 市"等后缀）或全拼。认不出返回空。 */
    Optional<RegionCenter> resolveCity(String city);

    /** region 是否在 scope 之内（含相等）。 */
    boolean within(RegionCenter region, RegionCenter scope);

    /** 从地址开头识别省 / 市 / 区县；scope 不为空时同名区划优先取它里面的。 */
    AddressMatchBO matchAddress(String address, RegionCenter scope);

    /** 离坐标最近的区县（不设区的市算作区县），用于逆地理编码。 */
    RegionCenter nearestDistrict(double lng, double lat);
}
