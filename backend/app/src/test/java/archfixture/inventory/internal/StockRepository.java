package archfixture.inventory.internal;

/** 违规：业务模块存在禁止的 internal 包。 */
public class StockRepository {
    public int load(long skuId) {
        return 0;
    }
}
