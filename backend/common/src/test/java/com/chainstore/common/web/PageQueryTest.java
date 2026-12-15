package com.chainstore.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.chainstore.common.error.BizException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PageQueryTest {

    private static final Set<String> ALLOWED = Set.of("createdAt", "id");

    @Test
    void defaultsAreFirstPageOfTwenty() {
        PageQuery query = new PageQuery();

        assertThat(query.getPageNo()).isEqualTo(1);
        assertThat(query.getPageSize()).isEqualTo(20);
        assertThat(query.offset()).isZero();
    }

    @Test
    void pageSizeAbove100IsClampedTo100() {
        PageQuery query = new PageQuery();
        query.setPageSize(1000);

        assertThat(query.getPageSize()).isEqualTo(100);
    }

    @Test
    void nonPositiveValuesFallBackToDefaults() {
        PageQuery query = new PageQuery();
        query.setPageNo(0);
        query.setPageSize(0);

        assertThat(query.getPageNo()).isEqualTo(1);
        assertThat(query.getPageSize()).isEqualTo(20);
    }

    @Test
    void offsetDoesNotOverflowOnHugePageNo() {
        PageQuery query = new PageQuery();
        query.setPageNo(Integer.MAX_VALUE);
        query.setPageSize(100);

        assertThat(query.offset()).isEqualTo((Integer.MAX_VALUE - 1L) * 100);
    }

    @Test
    void usesDefaultSortWhenNoneGiven() {
        assertThat(new PageQuery().sortOrders(ALLOWED, SortOrder.desc("createdAt")))
                .containsExactly(SortOrder.desc("createdAt"));
    }

    @Test
    void parsesMultipleSortParams() {
        PageQuery query = new PageQuery();
        query.setSort(List.of("createdAt,desc", "id,asc"));

        assertThat(query.sortOrders(ALLOWED)).containsExactly(SortOrder.desc("createdAt"), SortOrder.asc("id"));
    }

    @Test
    void singleSortParamSplitByCommaIsRejoined() {
        // Spring 把单个 sort=createdAt,desc 按逗号拆成两个元素
        PageQuery query = new PageQuery();
        query.setSort(List.of("createdAt", "desc"));

        assertThat(query.sortOrders(ALLOWED)).containsExactly(SortOrder.desc("createdAt"));
    }

    @Test
    void directionDefaultsToAsc() {
        PageQuery query = new PageQuery();
        query.setSort(List.of("id"));

        assertThat(query.sortOrders(ALLOWED)).containsExactly(SortOrder.asc("id"));
    }

    @Test
    void fieldOutsideWhitelistIsRejected() {
        PageQuery query = new PageQuery();
        query.setSort(List.of("password,desc"));

        assertThatThrownBy(() -> query.sortOrders(ALLOWED))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).code()).isEqualTo(100005);
    }

    @Test
    void sqlInjectionAttemptInSortIsRejected() {
        PageQuery query = new PageQuery();
        query.setSort(List.of("id;drop table x,asc"));

        assertThatThrownBy(() -> query.sortOrders(ALLOWED)).isInstanceOf(BizException.class);
    }

    @Test
    void unknownDirectionIsRejected() {
        PageQuery query = new PageQuery();
        query.setSort(List.of("id,sideways"));

        assertThatThrownBy(() -> query.sortOrders(ALLOWED)).isInstanceOf(BizException.class);
    }

    @Test
    void toPageMapsFieldsToColumnsFromWhitelistOnly() {
        PageQuery query = new PageQuery();
        query.setPageNo(3);
        query.setPageSize(10);
        query.setSort(List.of("createdAt,desc"));

        Page<Object> page = query.toPage(Map.of("createdAt", "created_at", "id", "id"));

        assertThat(page.getCurrent()).isEqualTo(3);
        assertThat(page.getSize()).isEqualTo(10);
        assertThat(page.orders()).hasSize(1);
        assertThat(page.orders().get(0).getColumn()).isEqualTo("created_at");
        assertThat(page.orders().get(0).isAsc()).isFalse();
    }

    @Test
    void pageResultCarriesPagingFields() {
        PageQuery query = new PageQuery();
        query.setPageNo(2);

        PageResult<String> result = PageResult.of(List.of("a"), query, 21);

        assertThat(result.pageNo()).isEqualTo(2);
        assertThat(result.pageSize()).isEqualTo(20);
        assertThat(result.total()).isEqualTo(21);
        assertThat(PageResult.empty(query).list()).isEmpty();
        assertThat(new PageResult<String>(null, 1, 20, 0).list()).isEmpty();
    }
}
