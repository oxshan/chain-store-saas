package com.chainstore.app.freight;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.ResultActions;

/** 物流公司字典：10 家初始化数据，含快递 100 编码。 */
class LogisticsCompanyTest extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;

    private static void expectTenCompanies(ResultActions result) throws Exception {
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(10))
                .andExpect(jsonPath("$.data[*].code", contains("SF", "JD", "ZTO", "YTO", "YD", "STO", "EMS", "YZPY", "JTSD", "DBKD")))
                .andExpect(jsonPath("$.data[*].name", contains("顺丰速运", "京东物流", "中通快递", "圆通速递", "韵达快递", "申通快递",
                        "EMS", "邮政快递包裹", "极兔速递", "德邦快递")))
                .andExpect(jsonPath("$.data[*].providerCode", contains("shunfeng", "jd", "zhongtong", "yuantong", "yunda",
                        "shentong", "ems", "youzhengguonei", "jtexpress", "debangkuaidi")));
    }

    @Test
    void mallEndpointIsPublic() throws Exception {
        expectTenCompanies(mvc.perform(get("/api/mall/v1/logistics-companies")));
    }

    @Test
    void merchantEndpointNeedsAMerchantToken() throws Exception {
        expectTenCompanies(mvc.perform(get("/api/merchant/v1/logistics-companies").header("Authorization", merchantToken(7201L))));
        mvc.perform(get("/api/merchant/v1/logistics-companies")).andExpect(status().isUnauthorized());
    }

    @Test
    void disabledCompaniesAreHidden() throws Exception {
        jdbc.sql("UPDATE ful_logistics_company SET enabled = 0 WHERE code = 'JD'").update();
        try {
            mvc.perform(get("/api/mall/v1/logistics-companies"))
                    .andExpect(jsonPath("$.data.length()").value(9))
                    .andExpect(jsonPath("$.data[1].code").value("ZTO"));
        } finally {
            jdbc.sql("UPDATE ful_logistics_company SET enabled = 1 WHERE code = 'JD'").update();
        }
    }
}
