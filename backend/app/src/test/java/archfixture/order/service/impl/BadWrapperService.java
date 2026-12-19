package archfixture.order.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import archfixture.order.model.GoodOrderEntity;

/** 违规：使用 MyBatis-Plus Wrappers / *Wrapper 构造查询与更新条件。 */
public class BadWrapperService {

    public LambdaQueryWrapper<GoodOrderEntity> lambdaQuery() {
        return Wrappers.lambdaQuery();
    }

    public QueryWrapper<GoodOrderEntity> queryWrapper() {
        return new QueryWrapper<>();
    }

    public UpdateWrapper<GoodOrderEntity> updateWrapper() {
        return new UpdateWrapper<>();
    }

    public LambdaUpdateWrapper<GoodOrderEntity> lambdaUpdateWrapper() {
        return new LambdaUpdateWrapper<>();
    }
}
