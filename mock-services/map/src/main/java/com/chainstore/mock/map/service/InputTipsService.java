package com.chainstore.mock.map.service;

import com.chainstore.mock.map.dto.InputTipsReqDTO;
import com.chainstore.mock.map.dto.InputTipsRspDTO;

/** 输入提示。 */
public interface InputTipsService {

    InputTipsRspDTO inputTips(InputTipsReqDTO req);
}
