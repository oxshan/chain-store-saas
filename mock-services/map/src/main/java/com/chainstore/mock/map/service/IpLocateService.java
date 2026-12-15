package com.chainstore.mock.map.service;

import com.chainstore.mock.map.dto.IpReqDTO;
import com.chainstore.mock.map.dto.IpRspDTO;

/** IP 定位。 */
public interface IpLocateService {

    /**
     * @param remoteAddr 请求来源 IP，{@code ip} 参数为空时用它
     */
    IpRspDTO locate(IpReqDTO req, String remoteAddr);
}
