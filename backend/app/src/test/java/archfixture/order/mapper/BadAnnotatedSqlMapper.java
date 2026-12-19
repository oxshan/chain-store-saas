package archfixture.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import archfixture.order.model.GoodOrderEntity;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 违规：使用 MyBatis SQL 注解，且 joinStock 跨表访问了库存模块的表。 */
@Mapper
public interface BadAnnotatedSqlMapper extends BaseMapper<GoodOrderEntity> {

    @Select("SELECT id FROM ord_order WHERE status = 'PENDING_PAYMENT'")
    List<Long> ownTablesOnly();

    @Select({"SELECT o.id FROM ord_order o", "JOIN inv_sku_stock s ON s.sku_id = o.id"})
    List<Long> joinStock();

    @Update("UPDATE ord_order SET status = 'CLOSED' WHERE id = #{id}")
    int closeOrder(long id);

    @Insert("INSERT INTO ord_order (id) VALUES (#{id})")
    int insertRaw(long id);

    @Delete("DELETE FROM ord_order WHERE id = #{id}")
    int deleteRaw(long id);
}
