package com.chainstore.app.region;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.app.support.IntegrationTest;
import com.chainstore.common.region.Region;
import com.chainstore.common.region.RegionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 行政区划：初始化数据（国家统计局省市区三级）与级联接口。 */
class RegionApiTest extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    RegionService regions;

    @Test
    void seedDataHasThreeConsistentLevels() {
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_region WHERE level = 1").query(Long.class).single()).isEqualTo(31);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_region WHERE level = 2").query(Long.class).single()).isEqualTo(342);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_region WHERE level = 3").query(Long.class).single()).isEqualTo(2975);
        // 每一行的上级都存在，且正好高一级；省的上级是 0
        assertThat(jdbc.sql("""
                SELECT COUNT(*) FROM sys_region c LEFT JOIN sys_region p ON p.code = c.parent_code
                WHERE (c.level = 1 AND c.parent_code <> '0') OR (c.level > 1 AND (p.code IS NULL OR p.level <> c.level - 1))
                """).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM sys_region WHERE code NOT REGEXP '^[0-9]{6}$' OR name = ''")
                .query(Long.class).single()).isZero();
    }

    @Test
    void cascadesFromProvinceToCityToDistrictWithoutLogin() throws Exception {
        mvc.perform(get("/api/mall/v1/regions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.length()").value(31))
                .andExpect(jsonPath("$.data[0].code").value("110000"))
                .andExpect(jsonPath("$.data[0].name").value("北京市"))
                .andExpect(jsonPath("$.data[0].level").value(1))
                .andExpect(jsonPath("$.data[0].leaf").value(false))
                .andExpect(jsonPath("$.data[30].name").value("新疆维吾尔自治区"));
        // parentCode 为空串或 0 也是省级
        mvc.perform(get("/api/mall/v1/regions").param("parentCode", "")).andExpect(jsonPath("$.data.length()").value(31));
        mvc.perform(get("/api/mall/v1/regions").param("parentCode", "0")).andExpect(jsonPath("$.data.length()").value(31));

        mvc.perform(get("/api/mall/v1/regions").param("parentCode", "440000"))
                .andExpect(jsonPath("$.data.length()").value(21))
                .andExpect(jsonPath("$.data[0].code").value("440100"))
                .andExpect(jsonPath("$.data[0].name").value("广州市"))
                .andExpect(jsonPath("$.data[0].level").value(2))
                .andExpect(jsonPath("$.data[0].leaf").value(false))
                // 东莞不设区：末级
                .andExpect(jsonPath("$.data[?(@.code == '441900')].name").value("东莞市"))
                .andExpect(jsonPath("$.data[?(@.code == '441900')].leaf").value(true));

        mvc.perform(get("/api/mall/v1/regions").param("parentCode", "440100"))
                .andExpect(jsonPath("$.data.length()").value(11))
                .andExpect(jsonPath("$.data[?(@.code == '440106')].name").value("天河区"))
                .andExpect(jsonPath("$.data[?(@.code == '440106')].level").value(3))
                .andExpect(jsonPath("$.data[?(@.code == '440106')].leaf").value(true));
    }

    @Test
    void unknownOrLeafParentReturnsAnEmptyList() throws Exception {
        for (String parent : new String[] {"999999", "441900", "440106", "' OR '1'='1"}) {
            mvc.perform(get("/api/mall/v1/regions").param("parentCode", parent))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value(0))
                    .andExpect(jsonPath("$.data").isArray())
                    .andExpect(jsonPath("$.data.length()").value(0));
        }
    }

    @Test
    void resolveValidatesTheChain() {
        assertThat(regions.resolve("310000", "310100", "310106")).hasValueSatisfying(path -> {
            assertThat(path.province().name()).isEqualTo("上海市");
            assertThat(path.city().name()).isEqualTo("市辖区");
            assertThat(path.district().name()).isEqualTo("静安区");
        });
        assertThat(regions.resolve("440000", "441900", null)).hasValueSatisfying(path -> assertThat(path.district()).isNull());
        assertThat(regions.resolve("440000", "441900", " ")).isPresent();

        assertThat(regions.resolve("440000", "441900", "440106")).isEmpty();
        assertThat(regions.resolve("310000", "310100", null)).isEmpty();
        assertThat(regions.resolve("310000", "440100", "440106")).isEmpty();
        assertThat(regions.resolve("310000", "310100", "440106")).isEmpty();
        assertThat(regions.resolve("310100", "310106", null)).isEmpty();
        assertThat(regions.resolve(null, null, null)).isEmpty();
        assertThat(regions.find("110000")).map(Region::name).contains("北京市");
        assertThat(regions.find("000000")).isEmpty();
        assertThat(regions.find(null)).isEmpty();
    }
}
