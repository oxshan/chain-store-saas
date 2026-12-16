package com.chainstore.app.customer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.chainstore.auth.api.CustomerApi;
import com.chainstore.auth.api.dto.CustomerAddressSnapshotDTO;
import com.chainstore.common.tenant.MerchantContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 收货地址（issue #2 验收标准：地址只能看到和修改自己的；默认地址唯一）。
 * 地址是平台级数据（跟顾客走、跨商户复用），所以这里的隔离是"顾客 A 读不到、改不了、删不了顾客 B 的地址"，
 * 同时验证同一顾客在两个商户的店铺里看到的是同一份地址。
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CustomerAddressTest extends CustomerTestSupport {

    private static final long MERCHANT_A = 7201L;
    private static final long MERCHANT_B = 7202L;

    private String shopA;
    private String shopB;

    @Autowired
    private CustomerApi customers;

    @BeforeAll
    void createShops() {
        shopA = createShop(MERCHANT_A, "ACTIVE");
        shopB = createShop(MERCHANT_B, "ACTIVE");
    }

    private static String body(String name, String province, String city, String district, String detail, Boolean isDefault) {
        return "{\"receiverName\":\"" + name + "\",\"receiverPhone\":\"13800138000\",\"provinceCode\":\"" + province
                + "\",\"cityCode\":\"" + city + "\",\"districtCode\":" + (district == null ? "null" : "\"" + district + "\"")
                + ",\"detail\":\"" + detail + "\"" + (isDefault == null ? "" : ",\"isDefault\":" + isDefault) + "}";
    }

    /** 上海市 / 市辖区 / 静安区 */
    private static String shanghai(String name, Boolean isDefault) {
        return body(name, "310000", "310100", "310106", "南京西路 1 号", isDefault);
    }

    private ResultActions create(Session session, String json) throws Exception {
        return mvc.perform(post(mall(shopA, "/addresses")).header("Authorization", session.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private long createOk(Session session, String json) throws Exception {
        MvcResult result = create(session, json).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andReturn();
        return Long.parseLong(data(result).get("id").asString());
    }

    private Map<String, Object> row(long id) {
        return jdbc.sql("SELECT * FROM auth_customer_address WHERE id = ?").param(id).query().singleRow();
    }

    private List<Long> defaultIds(Session session) {
        return jdbc.sql("SELECT id FROM auth_customer_address WHERE customer_id = ? AND is_default = 1 AND deleted = 0")
                .param(session.customerId()).query(Long.class).list();
    }

    // ---------- 增删改查 ----------

    @Test
    void createListUpdateDelete() throws Exception {
        Session me = login(shopA, newPhone());

        MvcResult created = create(me, body("  林知夏 ", "310000", "310100", "310106", " 南京西路 1 号 ", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.receiverName").value("林知夏"))
                .andExpect(jsonPath("$.data.receiverPhone").value("13800138000"))
                .andExpect(jsonPath("$.data.provinceCode").value("310000"))
                .andExpect(jsonPath("$.data.provinceName").value("上海市"))
                .andExpect(jsonPath("$.data.cityCode").value("310100"))
                .andExpect(jsonPath("$.data.cityName").value("市辖区"))
                .andExpect(jsonPath("$.data.districtCode").value("310106"))
                .andExpect(jsonPath("$.data.districtName").value("静安区"))
                .andExpect(jsonPath("$.data.detail").value("南京西路 1 号"))
                // 第一个地址自动成为默认地址
                .andExpect(jsonPath("$.data.isDefault").value(true))
                .andReturn();
        long id = Long.parseLong(data(created).get("id").asString());
        assertThat(row(id)).containsEntry("customer_id", me.customerId()).containsEntry("created_by", me.customerId());

        mvc.perform(put(mall(shopA, "/addresses/" + id)).header("Authorization", me.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("王五", "440000", "440100", "440106", "天河路 2 号", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(Long.toString(id)))
                .andExpect(jsonPath("$.data.receiverName").value("王五"))
                .andExpect(jsonPath("$.data.provinceName").value("广东省"))
                .andExpect(jsonPath("$.data.cityName").value("广州市"))
                .andExpect(jsonPath("$.data.districtName").value("天河区"))
                .andExpect(jsonPath("$.data.isDefault").value(true));

        mvc.perform(get(mall(shopA, "/addresses")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].detail").value("天河路 2 号"));

        mvc.perform(delete(mall(shopA, "/addresses/" + id)).header("Authorization", me.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.data").value((Object) null));
        mvc.perform(get(mall(shopA, "/addresses")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
        // 已删除的再删、再改、再设默认都是"不存在"
        mvc.perform(delete(mall(shopA, "/addresses/" + id)).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.code").value(123001));
        mvc.perform(put(mall(shopA, "/addresses/" + id)).header("Authorization", me.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(shanghai("x", null)))
                .andExpect(jsonPath("$.code").value(123001));
        mvc.perform(patch(mall(shopA, "/addresses/" + id + "/default")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.code").value(123001));
    }

    @Test
    void addressesFollowTheCustomerAcrossMerchants() throws Exception {
        Session me = login(shopA, newPhone());
        long id = createOk(me, shanghai("跨店", null));

        // 在商户 B 的店铺里看到、修改的是同一份地址
        mvc.perform(get(mall(shopB, "/addresses")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(Long.toString(id)));
        mvc.perform(put(mall(shopB, "/addresses/" + id)).header("Authorization", me.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(shanghai("在 B 店改的", null)))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(mall(shopA, "/addresses")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.data[0].receiverName").value("在 B 店改的"));
    }

    @Test
    void snapshotReadsOnlyTheSelectedAddressAcrossMerchantsWithoutChangingDefaults() throws Exception {
        Session owner = login(shopA, newPhone());
        long first = createOk(owner, shanghai("默认地址", null));
        long selected = createOk(owner, shanghai("收货人", false));
        Map<String, Object> before = row(selected);

        CustomerAddressSnapshotDTO snapshot = MerchantContext.callAs(MERCHANT_A,
                () -> customers.findAddressSnapshot(owner.customerId(), selected)).orElseThrow();

        assertThat(snapshot.getName()).isEqualTo("收货人");
        assertThat(snapshot.getPhone()).isEqualTo("13800138000");
        assertThat(snapshot.getProvinceCode()).isEqualTo("310000");
        assertThat(snapshot.getCityCode()).isEqualTo("310100");
        assertThat(snapshot.getDistrictCode()).isEqualTo("310106");
        assertThat(snapshot.getProvince()).isEqualTo("上海市");
        assertThat(snapshot.getCity()).isEqualTo("市辖区");
        assertThat(snapshot.getDistrict()).isEqualTo("静安区");
        assertThat(snapshot.getDetail()).isEqualTo("南京西路 1 号");
        assertThat(MerchantContext.callAs(MERCHANT_B, () -> customers.findAddressSnapshot(owner.customerId(), selected)))
                .contains(snapshot);
        assertThat(customers.findAddressSnapshot(owner.customerId(), selected)).contains(snapshot);
        assertThat(row(selected)).isEqualTo(before);
        assertThat(defaultIds(owner)).containsExactly(first);
    }

    @Test
    void snapshotHidesOtherCustomersMissingAndDeletedAddresses() throws Exception {
        Session owner = login(shopA, newPhone());
        Session other = login(shopB, newPhone());
        long addressId = createOk(owner, shanghai("收货人", null));
        Map<String, Object> before = row(addressId);

        for (long merchantId : List.of(MERCHANT_A, MERCHANT_B)) {
            assertThat(MerchantContext.callAs(merchantId, () -> customers.findAddressSnapshot(other.customerId(), addressId)))
                    .isEmpty();
        }
        assertThat(customers.findAddressSnapshot(owner.customerId(), Long.MAX_VALUE)).isEmpty();
        assertThat(row(addressId)).isEqualTo(before);

        mvc.perform(delete(mall(shopA, "/addresses/" + addressId)).header("Authorization", owner.bearer()))
                .andExpect(jsonPath("$.code").value(0));
        Map<String, Object> deleted = row(addressId);
        assertThat(customers.findAddressSnapshot(owner.customerId(), addressId)).isEmpty();
        assertThat(row(addressId)).isEqualTo(deleted);
    }

    @Test
    void snapshotRequiresAnActiveCustomer() throws Exception {
        Session owner = login(shopA, newPhone());
        long addressId = createOk(owner, shanghai("收货人", null));
        jdbc.sql("UPDATE auth_customer SET status = 'DISABLED' WHERE id = ?").param(owner.customerId()).update();
        assertThat(customers.findAddressSnapshot(owner.customerId(), addressId)).isEmpty();
        jdbc.sql("UPDATE auth_customer SET status = 'ACTIVE', deleted = 1 WHERE id = ?").param(owner.customerId()).update();
        assertThat(customers.findAddressSnapshot(owner.customerId(), addressId)).isEmpty();
    }

    // ---------- 隔离：只能看到和修改自己的 ----------

    @Test
    void customerCannotSeeUpdateDeleteOrDefaultAnotherCustomersAddress() throws Exception {
        Session alice = login(shopA, newPhone());
        Session bob = login(shopA, newPhone());
        long aliceAddress = createOk(alice, shanghai("Alice", null));
        long bobAddress = createOk(bob, shanghai("Bob", null));
        Map<String, Object> before = row(aliceAddress);

        // 读：列表里只有自己的
        mvc.perform(get(mall(shopA, "/addresses")).header("Authorization", bob.bearer()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(Long.toString(bobAddress)));

        // 改、删、设默认别人的地址：一律"不存在"（不是"无权限"，不泄露它存在）
        mvc.perform(put(mall(shopA, "/addresses/" + aliceAddress)).header("Authorization", bob.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(shanghai("被 Bob 改了", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(123001))
                .andExpect(jsonPath("$.msg").value("收货地址不存在"));
        mvc.perform(delete(mall(shopA, "/addresses/" + aliceAddress)).header("Authorization", bob.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(123001));
        mvc.perform(patch(mall(shopA, "/addresses/" + aliceAddress + "/default")).header("Authorization", bob.bearer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(123001));
        // 从另一个商户的店铺发起也一样
        mvc.perform(delete(mall(shopB, "/addresses/" + aliceAddress)).header("Authorization", bob.bearer()))
                .andExpect(jsonPath("$.code").value(123001));

        // Alice 的地址原封不动；Bob 自己的默认地址也没有被上面的失败请求清掉
        assertThat(row(aliceAddress)).isEqualTo(before);
        assertThat(defaultIds(alice)).containsExactly(aliceAddress);
        assertThat(defaultIds(bob)).containsExactly(bobAddress);
    }

    @Test
    void addressesRequireACustomerToken() throws Exception {
        mvc.perform(get(mall(shopA, "/addresses"))).andExpect(status().isUnauthorized());
        mvc.perform(post(mall(shopA, "/addresses")).contentType(MediaType.APPLICATION_JSON).content(shanghai("x", null)))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(mall(shopA, "/addresses")).header("Authorization", merchantToken(MERCHANT_A)))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(mall(shopA, "/addresses/1"))).andExpect(status().isUnauthorized());
        mvc.perform(patch(mall(shopA, "/addresses/1/default"))).andExpect(status().isUnauthorized());
    }

    // ---------- 默认地址唯一 ----------

    @Test
    void thereIsAtMostOneDefaultAddress() throws Exception {
        Session me = login(shopA, newPhone());
        long first = createOk(me, shanghai("第一个", null));
        long second = createOk(me, shanghai("第二个", false));
        assertThat(defaultIds(me)).containsExactly(first);

        // 新增时指定默认：原默认取消
        long third = createOk(me, shanghai("第三个", true));
        assertThat(defaultIds(me)).containsExactly(third);

        // 设为默认
        mvc.perform(patch(mall(shopA, "/addresses/" + second + "/default")).header("Authorization", me.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(Long.toString(second)))
                .andExpect(jsonPath("$.data.isDefault").value(true));
        assertThat(defaultIds(me)).containsExactly(second);
        // 重复设置同一个：幂等
        mvc.perform(patch(mall(shopA, "/addresses/" + second + "/default")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.code").value(0));
        assertThat(defaultIds(me)).containsExactly(second);

        // 修改时指定默认
        mvc.perform(put(mall(shopA, "/addresses/" + first)).header("Authorization", me.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(shanghai("第一个", true)))
                .andExpect(jsonPath("$.data.isDefault").value(true));
        assertThat(defaultIds(me)).containsExactly(first);

        // 列表：默认在最前，其余新的在前
        mvc.perform(get(mall(shopA, "/addresses")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].id").value(Long.toString(first)))
                .andExpect(jsonPath("$.data[0].isDefault").value(true))
                .andExpect(jsonPath("$.data[1].id").value(Long.toString(third)))
                .andExpect(jsonPath("$.data[1].isDefault").value(false))
                .andExpect(jsonPath("$.data[2].id").value(Long.toString(second)));

        // 修改时取消默认（整体更新，isDefault=false）：可以没有默认地址
        mvc.perform(put(mall(shopA, "/addresses/" + first)).header("Authorization", me.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(shanghai("第一个", false)))
                .andExpect(jsonPath("$.data.isDefault").value(false));
        assertThat(defaultIds(me)).isEmpty();

        // 删除默认地址后不会冒出第二个默认
        mvc.perform(patch(mall(shopA, "/addresses/" + third + "/default")).header("Authorization", me.bearer()));
        mvc.perform(delete(mall(shopA, "/addresses/" + third)).header("Authorization", me.bearer()));
        assertThat(defaultIds(me)).isEmpty();
    }

    @Test
    void concurrentSetDefaultLeavesExactlyOneDefault() throws Exception {
        Session me = login(shopA, newPhone());
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ids.add(createOk(me, shanghai("并发 " + i, null)));
        }
        ExecutorService pool = Executors.newFixedThreadPool(ids.size());
        try {
            for (int round = 0; round < 5; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> futures = new ArrayList<>();
                for (long id : ids) {
                    futures.add(pool.submit(() -> {
                        start.await(10, TimeUnit.SECONDS);
                        MvcResult result = mvc.perform(patch(mall(shopA, "/addresses/" + id + "/default"))
                                .header("Authorization", me.bearer())).andReturn();
                        return json.readTree(result.getResponse().getContentAsString()).get("code").asInt();
                    }));
                }
                start.countDown();
                for (Future<Integer> future : futures) {
                    assertThat(future.get(30, TimeUnit.SECONDS)).isZero();
                }
                assertThat(defaultIds(me)).as("第 " + round + " 轮").hasSize(1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------- 校验与上限 ----------

    @Test
    void regionCodesMustFormAValidProvinceCityDistrictChain() throws Exception {
        Session me = login(shopA, newPhone());

        // 市不属于省
        create(me, body("x", "110000", "310100", "310106", "d", null)).andExpect(jsonPath("$.code").value(120001));
        // 区不属于市
        create(me, body("x", "310000", "310100", "110101", "d", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(120001))
                .andExpect(jsonPath("$.msg").value("所选省市区不正确"));
        // 级别不对：省的位置填了市
        create(me, body("x", "310100", "310100", "310106", "d", null)).andExpect(jsonPath("$.code").value(120001));
        // 编码不存在
        create(me, body("x", "990000", "990100", "990101", "d", null)).andExpect(jsonPath("$.code").value(120001));
        // 有区县的市必须选到区
        create(me, body("x", "310000", "310100", null, "d", null)).andExpect(jsonPath("$.code").value(120001));
        // 不设区的市（东莞）：不能带区，只到市
        create(me, body("x", "440000", "441900", "440106", "d", null)).andExpect(jsonPath("$.code").value(120001));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM auth_customer_address WHERE customer_id = ?").param(me.customerId())
                .query(Long.class).single()).isZero();

        long id = createOk(me, body("东莞收货人", "440000", "441900", null, "松山湖大道 1 号", null));
        assertThat(row(id).get("district_code")).isNull();
        mvc.perform(get(mall(shopA, "/addresses")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.data[0].cityName").value("东莞市"))
                .andExpect(jsonPath("$.data[0].districtCode").value((Object) null))
                .andExpect(jsonPath("$.data[0].districtName").value((Object) null));

        // 从不设区的市改到普通城市再改回来：district_code 能正确写入和清空
        mvc.perform(put(mall(shopA, "/addresses/" + id)).header("Authorization", me.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(shanghai("搬家", null)))
                .andExpect(jsonPath("$.data.districtCode").value("310106"));
        mvc.perform(put(mall(shopA, "/addresses/" + id)).header("Authorization", me.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("搬回来", "440000", "441900", null, "松山湖大道 1 号", null)))
                .andExpect(jsonPath("$.code").value(0));
        assertThat(row(id).get("district_code")).isNull();
        // 修改时地区不合法：不改动原数据
        mvc.perform(put(mall(shopA, "/addresses/" + id)).header("Authorization", me.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(body("坏", "110000", "310100", "310106", "d", null)))
                .andExpect(jsonPath("$.code").value(120001));
        assertThat(row(id).get("receiver_name")).isEqualTo("搬回来");
    }

    @Test
    void fieldsAreValidated() throws Exception {
        Session me = login(shopA, newPhone());

        create(me, "{}").andExpect(status().isOk()).andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors.length()").value(5));
        create(me, body("", "310000", "310100", "310106", "d", null)).andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("receiverName"));
        create(me, body("字".repeat(31), "310000", "310100", "310106", "d", null)).andExpect(jsonPath("$.code").value(100001));
        create(me, body("x", "310000", "310100", "310106", "字".repeat(121), null)).andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("detail"));
        create(me, shanghai("x", null).replace("13800138000", "02112345678")).andExpect(jsonPath("$.code").value(100001))
                .andExpect(jsonPath("$.data.errors[0].field").value("receiverPhone"));
        // 最大长度可以保存
        createOk(me, body("字".repeat(30), "310000", "310100", "310106", "字".repeat(120), null));
        // 路径里的 id 不是数字
        mvc.perform(delete(mall(shopA, "/addresses/abc")).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.code").value(100002));
    }

    @Test
    void aCustomerCanSaveAtMost20Addresses() throws Exception {
        Session me = login(shopA, newPhone());
        for (int i = 0; i < 20; i++) {
            createOk(me, shanghai("地址 " + i, null));
        }

        create(me, shanghai("第 21 个", true))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(122005))
                .andExpect(jsonPath("$.msg").value("收货地址最多保存 20 个"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM auth_customer_address WHERE customer_id = ? AND deleted = 0")
                .param(me.customerId()).query(Long.class).single()).isEqualTo(20);
        // 被拒绝的新增不影响原来的默认地址
        assertThat(defaultIds(me)).hasSize(1);

        // 删掉一个后可以再加
        long anyId = jdbc.sql("SELECT MIN(id) FROM auth_customer_address WHERE customer_id = ? AND deleted = 0")
                .param(me.customerId()).query(Long.class).single();
        mvc.perform(delete(mall(shopA, "/addresses/" + anyId)).header("Authorization", me.bearer()))
                .andExpect(jsonPath("$.code").value(0));
        createOk(me, shanghai("补一个", null));
    }
}
