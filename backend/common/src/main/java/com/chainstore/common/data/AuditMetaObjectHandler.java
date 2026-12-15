package com.chainstore.common.data;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.chainstore.common.security.LoginUser;
import java.time.Clock;
import java.time.LocalDateTime;
import org.apache.ibatis.reflection.MetaObject;

/** 自动填充公共列：createdAt / updatedAt / createdBy / updatedBy。 */
public class AuditMetaObjectHandler implements MetaObjectHandler {

    private final Clock clock;

    public AuditMetaObjectHandler(Clock clock) {
        this.clock = clock;
    }

    @Override
    public void insertFill(MetaObject metaObject) {
        LocalDateTime now = LocalDateTime.now(clock);
        strictInsertFill(metaObject, "createdAt", LocalDateTime.class, now);
        strictInsertFill(metaObject, "updatedAt", LocalDateTime.class, now);
        Long userId = currentUserId();
        if (userId != null) {
            strictInsertFill(metaObject, "createdBy", Long.class, userId);
            strictInsertFill(metaObject, "updatedBy", Long.class, userId);
        }
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        // 更新时总是覆盖（strictUpdateFill 在字段已有值时不填，查出来再保存的实体会带着旧值）
        if (metaObject.hasSetter("updatedAt")) {
            metaObject.setValue("updatedAt", LocalDateTime.now(clock));
        }
        Long userId = currentUserId();
        if (userId != null && metaObject.hasSetter("updatedBy")) {
            metaObject.setValue("updatedBy", userId);
        }
    }

    private static Long currentUserId() {
        return LoginUser.current().map(LoginUser::userId).orElse(null);
    }
}
