package com.chainstore.mock.map;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 区划中心点数据与后端 {@code sys_region} 对齐：每个编码都有中心点，上级、名称、层级一致；坐标在中国范围内；
 * 用上级中心点代替的（approximate=1）只占少数且不包括省。
 *
 * <p>直接读两边的迁移脚本（仓库里的相对路径），后端改了区划数据而这里没重新生成时这个测试会失败。
 */
class RegionCenterDataTest {

    private static final Path SYS_REGION = Path.of("../../backend/app/src/main/resources/db/migration");
    private static final Path REGION_CENTER = Path.of("src/main/resources/db/migration/V202612152141__init_region_center.sql");
    private static final Pattern SYS_ROW = Pattern.compile("\\('(\\d+)','(\\d+)','([^']+)',(\\d)\\)");
    private static final Pattern CENTER_ROW = Pattern.compile(
            "\\('(\\d+)','(\\d+)','([^']+)',(\\d),'([a-z]*)',([\\d.]+),([\\d.]+),([01])\\)");

    private record Row(String parent, String name, int level) {
    }

    @Test
    void everySysRegionCodeHasAMatchingCenter() throws IOException {
        Map<String, Row> sys = new HashMap<>();
        try (Stream<Path> files = Files.list(SYS_REGION)) {
            for (Path file : files.filter(f -> f.getFileName().toString().contains("region")).sorted().toList()) {
                Matcher m = SYS_ROW.matcher(Files.readString(file, StandardCharsets.UTF_8));
                while (m.find()) {
                    sys.put(m.group(1), new Row(m.group(2), m.group(3), Integer.parseInt(m.group(4))));
                }
            }
        }
        assertThat(sys).hasSizeGreaterThan(3000);

        Map<String, Row> centers = new HashMap<>();
        int approximate = 0;
        Matcher m = CENTER_ROW.matcher(Files.readString(REGION_CENTER, StandardCharsets.UTF_8));
        while (m.find()) {
            String adcode = m.group(1);
            centers.put(adcode, new Row(m.group(2), m.group(3), Integer.parseInt(m.group(4))));
            BigDecimal lng = new BigDecimal(m.group(6));
            BigDecimal lat = new BigDecimal(m.group(7));
            assertThat(lng.doubleValue()).as("%s 经度", adcode).isBetween(73.0, 136.0);
            assertThat(lat.doubleValue()).as("%s 纬度", adcode).isBetween(3.0, 54.0);
            if (m.group(8).equals("1")) {
                approximate++;
                assertThat(Integer.parseInt(m.group(4))).as("%s 省级必须有真实坐标", adcode).isGreaterThan(1);
            }
        }

        assertThat(centers).isEqualTo(sys);
        assertThat(approximate).as("用上级中心点代替的区划数").isLessThan(200);
    }
}
