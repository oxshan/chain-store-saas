#!/usr/bin/env python3
"""生成 region_center 初始化脚本（省 / 市 / 区县中心点）。

数据来源：xiangyuecn/AreaCity-JsSpider-StatsGov（MIT License）2023.240319.250114 版发布包
  - ok_geo.csv（ok_geo.csv.7z 解压）：省市区中心点坐标，高德 GCJ-02 坐标系
  - ok_data_level3.csv（ok_data_level3-4.csv.7z 解压）：名称拼音
编码与名称以仓库里的 sys_region 为准（backend/app/src/main/resources/db/migration/V202612151831__common_init_region_data.sql），
每个 sys_region 编码都会输出一行；数据集里没有坐标的（主要是经济开发区、"省直辖县级行政区划" 这类统计用的虚拟区划）
用上级的中心点代替并标 approximate=1，逆地理编码不会落到这些区划上。

用法：python3 -I gen_region_center.py ok_geo.csv ok_data_level3.csv sys_region.sql > V..__init_region_center.sql
"""
import csv
import re
import sys

csv.field_size_limit(1 << 30)


def main(geo_csv, level3_csv, region_sql):
    geo = {}
    with open(geo_csv, encoding='utf-8-sig') as f:
        for r in csv.DictReader(f):
            if r['geo'] == 'EMPTY':
                continue
            lng, lat = r['geo'].split()
            geo[r['id'].ljust(6, '0')] = (r['name'], lng, lat)
    pinyin = {}
    with open(level3_csv, encoding='utf-8-sig') as f:
        for r in csv.DictReader(f):
            pinyin[r['id'].ljust(6, '0')] = r['pinyin'].replace(' ', '')
    regions = []
    text = open(region_sql, encoding='utf-8').read()
    for m in re.finditer(r"\('(\d+)','(\d+)','([^']+)',(\d)\)", text):
        regions.append((m.group(1), m.group(2), m.group(3), int(m.group(4))))
    if not regions:
        sys.exit('sys_region 脚本里没有数据')

    by_code = {r[0]: r for r in regions}
    resolved = {}

    def center(code):
        """返回 (lng, lat, approximate)。"""
        if code in resolved:
            return resolved[code]
        code_, parent, name, level = by_code[code]
        if code in geo:
            result = (geo[code][1], geo[code][2], 0)
        else:
            if parent == '0':
                sys.exit('省级区划缺少坐标：' + code)
            lng, lat, approx = center(parent)
            # 与上级同名（如嘉峪关市下的"嘉峪关市"）就是同一块地方，不算近似
            same = by_code[parent][2] == name or geo.get(parent, ('',))[0] == name
            result = (lng, lat, approx if same else 1)
        resolved[code] = result
        return result

    out = sys.stdout
    out.write('-- 省 / 市 / 区县中心点（由 scripts/gen_region_center.py 生成，不要手改）。\n')
    out.write('-- 坐标来源：xiangyuecn/AreaCity-JsSpider-StatsGov 2023.240319.250114 版（MIT License），高德 GCJ-02 坐标系。\n')
    out.write('-- 编码、名称、层级与后端 sys_region 一致；approximate=1 表示数据集里没有这个区划的坐标，用的是上级中心点。\n')
    rows = []
    for code, parent, name, level in regions:
        lng, lat, approx = center(code)
        rows.append("('%s','%s','%s',%d,'%s',%s,%s,%d)" % (code, parent, name, level, pinyin.get(code, ''), lng, lat, approx))
    for i in range(0, len(rows), 500):
        out.write('INSERT INTO region_center (adcode, parent_adcode, name, level, pinyin, lng, lat, approximate) VALUES\n')
        out.write(',\n'.join(rows[i:i + 500]))
        out.write(';\n')


if __name__ == '__main__':
    main(*sys.argv[1:4])
