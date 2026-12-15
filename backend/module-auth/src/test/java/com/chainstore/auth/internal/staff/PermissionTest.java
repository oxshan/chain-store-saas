package com.chainstore.auth.internal.staff;

import static org.assertj.core.api.Assertions.assertThat;

import com.chainstore.auth.api.StaffRole;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** 角色 → 权限点映射（PRD 4.1「店长权限边界」）。 */
class PermissionTest {

    private static final Set<String> OWNER_ONLY = Set.of(
            "member:edit", "member:adjust-points", "marketing:edit", "shop-settings:edit", "decoration:edit",
            "store:edit", "product:edit");

    @Test
    void ownerAndAdminHaveEveryPermission() {
        Set<String> all = new HashSet<>();
        Arrays.stream(Permission.values()).forEach(p -> all.add(p.code()));
        assertThat(Permission.codesOf(StaffRole.OWNER)).isEqualTo(all);
        assertThat(Permission.codesOf(StaffRole.ADMIN)).isEqualTo(all);
    }

    @Test
    void storeManagerIsReadOnlyForMembersMarketingAndSettingsButRunsTheStore() {
        Set<String> manager = Permission.codesOf(StaffRole.STORE_MANAGER);
        assertThat(manager).doesNotContainAnyElementsOf(OWNER_ONLY);
        assertThat(manager).contains("member:view", "marketing:view", "shop-settings:view",
                "product:store-edit", "inventory:edit", "order:manage", "pickup:verify", "after-sale:manage", "staff:manage",
                "store:pickup-settings");
    }

    @Test
    void clerkHandlesOrdersAndPickupOnly() {
        assertThat(Permission.codesOf(StaffRole.CLERK)).containsExactlyInAnyOrder(
                "dashboard:view", "store:view", "product:view", "inventory:view", "order:view", "pickup:verify");
    }

    @Test
    void codesAreUniqueAndWellFormed() {
        assertThat(Arrays.stream(Permission.values()).map(Permission::code).distinct().count()).isEqualTo(Permission.values().length);
        Arrays.stream(Permission.values()).forEach(p -> assertThat(p.code()).matches("[a-z-]+:[a-z-]+"));
        assertThat(Permission.isKnown("member:adjust-points")).isTrue();
        assertThat(Permission.isKnown("member:adjust-point")).isFalse();
    }
}
