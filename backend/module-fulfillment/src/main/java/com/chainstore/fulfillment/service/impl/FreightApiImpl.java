package com.chainstore.fulfillment.service.impl;

import com.chainstore.fulfillment.api.FreightApi;
import com.chainstore.fulfillment.service.FreightTemplateService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** {@link FreightApi} 跨模块实现。 */
@Service
@RequiredArgsConstructor
public class FreightApiImpl implements FreightApi {

    private final FreightTemplateService freightTemplateService;

    @Override
    public FreightQuote calculate(FreightRequest request) {
        return freightTemplateService.calculate(request);
    }
}
