package com.chainstore.app.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/** 员工管理：老板 / 管理员管全部；店长只能管本店店员；停用后旧 token 立即失效；商户隔离。 */
@Timeout(60)
class StaffManagementTest extends StaffTestSupport {

    private static final String STAFF = "/api/merchant/v1/staff";

    private ResultActions create(String token, String phone, String name, String role, long... storeIds) throws Exception {
        List<String> ids = new ArrayList<>();
        for (long storeId : storeIds) {
            ids.add("\"" + storeId + "\"");
        }
        return mvc.perform(auth(json(post(STAFF), "{\"phone\":\"%s\",\"name\":%s,\"role\":\"%s\",\"storeIds\":[%s]}"
                .formatted(phone, name == null ? "null" : "\"" + name + "\"", role, String.join(",", ids))), token));
    }

    private ResultActions setStatus(String token, long staffId, String status) throws Exception {
        return mvc.perform(auth(json(patch(STAFF + "/" + staffId + "/status"), "{\"status\":\"%s\"}".formatted(status)), token));
    }

    private static long idOf(JsonNode node) {
        return Long.parseLong(node.get("id").asString());
    }

    @Test
    void ownerAddsStaffWhoFirstLogInBySms() throws Exception {
        long m = newMerchant();
        long store = newStore(m, "静安店");
        String owner = loginAs(m, "OWNER");
        String phone = randomPhone();

        JsonNode created = data(create(owner, phone, "周明远", "STORE_MANAGER", store));
        assertThat(created.get("role").asString()).isEqualTo("STORE_MANAGER");
        assertThat(created.get("name").asString()).isEqualTo("周明远");
        assertThat(created.get("phone").asString()).isEqualTo(phone);
        assertThat(created.get("status").asString()).isEqualTo("ACTIVE");
        assertThat(created.get("passwordSet").asBoolean()).isFalse();
        assertThat(created.get("allLocations").asBoolean()).isFalse();
        assertThat(created.get("editable").asBoolean()).isTrue();
        assertThat(created.get("stores")).hasSize(1);
        assertThat(created.get("stores").get(0).get("name").asString()).isEqualTo("静安店");

        // 新员工没有密码：用验证码登录，进入本商户
        passwordLogin(phone, PASSWORD).andExpect(jsonPath("$.code").value(121002));
        JsonNode login = data(smsLogin(phone, requestCode(phone)));
        assertThat(login.get("session").get("merchantId").asString()).isEqualTo(id(m));
        assertThat(login.get("session").get("role").asString()).isEqualTo("STORE_MANAGER");

        // 管理员不记门店
        JsonNode admin = data(create(owner, randomPhone(), "总部管理员", "ADMIN", store));
        assertThat(admin.get("allLocations").asBoolean()).isTrue();
        assertThat(admin.get("stores")).isEmpty();

        JsonNode page = data(mvc.perform(auth(get(STAFF).param("pageSize", "10"), owner)));
        assertThat(page.get("total").asLong()).isEqualTo(3);
        JsonNode filtered = data(mvc.perform(auth(get(STAFF).param("keyword", phone.substring(5)), owner)));
        assertThat(filtered.get("list")).hasSize(1);
        assertThat(filtered.get("list").get(0).get("id").asString()).isEqualTo(created.get("id").asString());
        assertThat(data(mvc.perform(auth(get(STAFF).param("role", "ADMIN"), owner))).get("total").asLong()).isEqualTo(1);
        assertThat(data(mvc.perform(auth(get(STAFF).param("storeId", id(store)), owner))).get("total").asLong()).isEqualTo(1);
        // LIKE 通配符按字面匹配
        assertThat(data(mvc.perform(auth(get(STAFF).param("keyword", "%"), owner))).get("total").asLong()).isZero();
        mvc.perform(auth(get(STAFF).param("sort", "phone,asc"), owner)).andExpect(jsonPath("$.code").value(100005));
    }

    @Test
    void creationRules() throws Exception {
        long m = newMerchant();
        long store = newStore(m, "一店");
        long foreignStore = newStore(newMerchant(), "别家的店");
        String admin = loginAs(m, "ADMIN");

        create(admin, randomPhone(), "老板二号", "OWNER").andExpect(jsonPath("$.code").value(122007));
        create(admin, randomPhone(), "没门店的店员", "CLERK").andExpect(jsonPath("$.code").value(122008));
        create(admin, randomPhone(), "别家门店", "CLERK", foreignStore).andExpect(jsonPath("$.code").value(122009));
        create(admin, randomPhone(), null, "CLERK", store).andExpect(jsonPath("$.code").value(122013));
        create(admin, "12345", "手机号不对", "CLERK", store).andExpect(jsonPath("$.code").value(100001));

        String phone = randomPhone();
        data(create(admin, phone, "店员甲", "CLERK", store));
        create(admin, phone, "店员甲", "CLERK", store).andExpect(jsonPath("$.code").value(122006));
    }

    @Test
    void existingAccountFromAnotherMerchantIsReusedWithItsName() throws Exception {
        long a = newMerchant();
        long b = newMerchant();
        String phone = randomPhone();
        long accountId = account(phone, "原来的名字", PASSWORD);
        staff(a, accountId, "OWNER");
        String ownerB = loginAs(b, "OWNER");

        JsonNode created = data(create(ownerB, phone, "新名字", "ADMIN"));
        assertThat(created.get("name").asString()).isEqualTo("原来的名字");
        assertThat(created.get("passwordSet").asBoolean()).isTrue();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM auth_staff_account WHERE phone = ?").param(phone).query(Long.class).single()).isEqualTo(1);
        // 现在这个账号属于两个商户
        assertThat(data(passwordLogin(phone, PASSWORD)).get("merchants")).hasSize(2);
    }

    @Test
    void storeManagerManagesOnlyClerksOfOwnStores() throws Exception {
        long m = newMerchant();
        long mine = newStore(m, "静安店");
        long other = newStore(m, "徐汇店");
        String owner = loginAs(m, "OWNER");
        String phone = randomPhone();
        long managerId = staff(m, account(phone, "店长", PASSWORD), "STORE_MANAGER", mine);
        String manager = bearer(data(passwordLogin(phone, PASSWORD)).get("session"));
        long otherClerk = idOf(data(create(owner, randomPhone(), "他店店员", "CLERK", other)));
        long sharedClerk = idOf(data(create(owner, randomPhone(), "两店店员", "CLERK", mine, other)));
        long otherManager = idOf(data(create(owner, randomPhone(), "他店店长", "STORE_MANAGER", mine)));

        // 只能分配店员、只能分配本店
        create(manager, randomPhone(), "店长二号", "STORE_MANAGER", mine).andExpect(jsonPath("$.code").value(122007));
        create(manager, randomPhone(), "管理员", "ADMIN").andExpect(jsonPath("$.code").value(122007));
        create(manager, randomPhone(), "去他店", "CLERK", other).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(101002));
        long myClerk = idOf(data(create(manager, randomPhone(), "本店店员", "CLERK", mine)));

        // 列表：只有门店与本店有交集的店员
        JsonNode list = data(mvc.perform(auth(get(STAFF), manager))).get("list");
        List<Long> ids = new ArrayList<>();
        list.forEach(item -> ids.add(idOf(item)));
        assertThat(ids).containsExactlyInAnyOrder(myClerk, sharedClerk);
        list.forEach(item -> assertThat(item.get("editable").asBoolean()).isEqualTo(idOf(item) == myClerk));
        mvc.perform(auth(get(STAFF).param("storeId", id(other)), manager)).andExpect(status().isForbidden());

        // 他店店员、跨店店员、店长、自己：不能改
        setStatus(manager, otherClerk, "DISABLED").andExpect(status().isForbidden());
        setStatus(manager, sharedClerk, "DISABLED").andExpect(status().isForbidden());
        setStatus(manager, otherManager, "DISABLED").andExpect(status().isForbidden());
        mvc.perform(auth(json(put(STAFF + "/" + managerId), "{\"role\":\"STORE_MANAGER\",\"storeIds\":[\"%d\"]}".formatted(other)), manager))
                .andExpect(status().isForbidden());
        // 本店店员可以改，但不能升成店长、不能调去他店
        mvc.perform(auth(json(put(STAFF + "/" + myClerk), "{\"role\":\"STORE_MANAGER\",\"storeIds\":[\"%d\"]}".formatted(mine)), manager))
                .andExpect(jsonPath("$.code").value(122007));
        mvc.perform(auth(json(put(STAFF + "/" + myClerk), "{\"role\":\"CLERK\",\"storeIds\":[\"%d\"]}".formatted(other)), manager))
                .andExpect(status().isForbidden());
        assertThat(data(setStatus(manager, myClerk, "DISABLED")).get("status").asString()).isEqualTo("DISABLED");

        assertThat(jdbc.sql("SELECT status FROM auth_merchant_staff WHERE id = ?").param(otherClerk).query(String.class).single())
                .isEqualTo("ACTIVE");
    }

    @Test
    void ownerAccountAndSelfCannotBeChanged() throws Exception {
        long m = newMerchant();
        String phone = randomPhone();
        long ownerId = staff(m, account(phone, "老板", PASSWORD), "OWNER");
        String owner = bearer(data(passwordLogin(phone, PASSWORD)).get("session"));
        String adminPhone = randomPhone();
        long adminId = staff(m, account(adminPhone, "管理员", PASSWORD), "ADMIN");
        String admin = bearer(data(passwordLogin(adminPhone, PASSWORD)).get("session"));

        setStatus(admin, ownerId, "DISABLED").andExpect(jsonPath("$.code").value(122011));
        mvc.perform(auth(json(put(STAFF + "/" + ownerId), "{\"role\":\"ADMIN\"}"), admin)).andExpect(jsonPath("$.code").value(122011));
        setStatus(owner, ownerId, "DISABLED").andExpect(jsonPath("$.code").value(122011));
        setStatus(admin, adminId, "DISABLED").andExpect(jsonPath("$.code").value(122010));
        // 状态是枚举：不认识的值按请求格式错误处理（与其他枚举字段一致）
        setStatus(admin, adminId, "GONE").andExpect(jsonPath("$.code").value(100002));
        setStatus(owner, 123L, "DISABLED").andExpect(jsonPath("$.code").value(123002));
    }

    @Test
    void disablingStaffRevokesTheirTokenImmediatelyAndReEnablingDoesNotReviveIt() throws Exception {
        long m = newMerchant();
        long store = newStore(m, "一店");
        String owner = loginAs(m, "OWNER");
        String phone = randomPhone();
        long clerkId = staff(m, account(phone, "店员", PASSWORD), "CLERK", store);
        String clerk = bearer(data(passwordLogin(phone, PASSWORD)).get("session"));
        mvc.perform(auth(get("/api/merchant/v1/me/context"), clerk)).andExpect(status().isOk());

        data(setStatus(owner, clerkId, "DISABLED"));
        mvc.perform(auth(get("/api/merchant/v1/me/context"), clerk)).andExpect(status().isUnauthorized());
        // 停用后不能再进入这个商户
        assertThat(data(passwordLogin(phone, PASSWORD)).get("merchants").get(0).get("selectable").asBoolean()).isFalse();

        data(setStatus(owner, clerkId, "ACTIVE"));
        mvc.perform(auth(get("/api/merchant/v1/me/context"), clerk)).andExpect(status().isUnauthorized());
        assertThat(redis.hasKey("auth:staff-not-before:" + clerkId)).isTrue();
    }

    @Test
    void changingRoleRevokesTokensBecauseTheyCarryTheRole() throws Exception {
        long m = newMerchant();
        long store = newStore(m, "一店");
        String owner = loginAs(m, "OWNER");
        String phone = randomPhone();
        long staffId = staff(m, account(phone, "员工", PASSWORD), "CLERK", store);
        String clerk = bearer(data(passwordLogin(phone, PASSWORD)).get("session"));

        JsonNode updated = data(mvc.perform(auth(json(put(STAFF + "/" + staffId), "{\"role\":\"ADMIN\",\"storeIds\":[]}"), owner)));
        assertThat(updated.get("role").asString()).isEqualTo("ADMIN");
        assertThat(updated.get("allLocations").asBoolean()).isTrue();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM auth_staff_location_relation WHERE staff_id = ?").param(staffId).query(Long.class).single())
                .isZero();
        mvc.perform(auth(get("/api/merchant/v1/me/context"), clerk)).andExpect(status().isUnauthorized());
    }

    @Test
    void merchantsCannotSeeOrTouchEachOthersStaff() throws Exception {
        long a = newMerchant();
        long b = newMerchant();
        long storeB = newStore(b, "B 店");
        String ownerA = loginAs(a, "OWNER");
        String ownerB = loginAs(b, "OWNER");
        long clerkB = idOf(data(create(ownerB, randomPhone(), "B 的店员", "CLERK", storeB)));

        JsonNode listA = data(mvc.perform(auth(get(STAFF), ownerA)));
        assertThat(listA.get("total").asLong()).isEqualTo(1);
        listA.get("list").forEach(item -> assertThat(idOf(item)).isNotEqualTo(clerkB));
        // 别的商户的员工按不存在处理
        setStatus(ownerA, clerkB, "DISABLED").andExpect(status().isOk()).andExpect(jsonPath("$.code").value(123002));
        mvc.perform(auth(json(put(STAFF + "/" + clerkB), "{\"role\":\"CLERK\",\"storeIds\":[\"%d\"]}".formatted(storeB)), ownerA))
                .andExpect(jsonPath("$.code").value(123002));
        // 不能把别的商户的门店分配给本商户员工
        create(ownerA, randomPhone(), "A 的店员", "CLERK", storeB).andExpect(jsonPath("$.code").value(122009));
        // B 的员工 token 里的 merchantId 是 B，不能伪造成 A：换签名就无效，换 merchantId 则员工在 A 不存在
        mvc.perform(auth(get(STAFF), "Bearer " + tokens.issue(com.chainstore.common.security.LoginUser.merchant(clerkB, a, "OWNER"))))
                .andExpect(status().isUnauthorized());

        assertThat(jdbc.sql("SELECT status FROM auth_merchant_staff WHERE id = ?").param(clerkB).query(String.class).single())
                .isEqualTo("ACTIVE");
    }

    @Test
    void concurrentAddsOfTheSamePhoneCreateOneStaff() throws Exception {
        long m = newMerchant();
        long store = newStore(m, "一店");
        String owner = loginAs(m, "OWNER");
        String phone = randomPhone();
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<Integer> task = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    String body = create(owner, phone, "并发店员", "CLERK", store).andReturn().getResponse().getContentAsString();
                    return json.readTree(body).get("code").asInt();
                };
                results.add(pool.submit(task));
            }
            start.countDown();
            List<Integer> codes = new ArrayList<>();
            for (Future<Integer> result : results) {
                codes.add(result.get(30, TimeUnit.SECONDS));
            }
            assertThat(codes).containsOnly(0, 122006);
            assertThat(codes.stream().filter(c -> c == 0).count()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.sql("SELECT COUNT(*) FROM auth_staff_account WHERE phone = ?").param(phone).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM auth_merchant_staff s JOIN auth_staff_account a ON a.id = s.account_id WHERE a.phone = ?")
                .param(phone).query(Long.class).single()).isEqualTo(1);
    }
}
