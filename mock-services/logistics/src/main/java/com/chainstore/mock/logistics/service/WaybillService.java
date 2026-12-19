package com.chainstore.mock.logistics.service;

import com.chainstore.mock.logistics.bo.AdvanceResultBO;
import com.chainstore.mock.logistics.bo.WaybillPageBO;
import com.chainstore.mock.logistics.bo.WaybillPageDetailBO;
import com.chainstore.mock.logistics.dto.WaybillDetailRspDTO;
import com.chainstore.mock.logistics.dto.WaybillRspDTO;
import com.chainstore.mock.logistics.enums.SubscribeOutcome;
import com.chainstore.mock.logistics.enums.TrackState;
import com.chainstore.mock.logistics.model.Waybill;
import java.util.List;
import java.util.Optional;

/**
 * 运单的生命周期：创建（已揽收）→ 自动或手动推进 → 签收 / 退签后结束。
 *
 * <p>每次推进追加一条轨迹；运单已订阅时同时生成一条推送任务（全量轨迹）。
 */
public interface WaybillService {

    int MAX_LIST_SIZE = 200;

    /** 查运单；不存在就新建，带一条「已揽收」轨迹。 */
    Waybill findOrCreate(String com, String num);

    /** 订阅：记下回调地址和 salt，并马上推送一次当前的全量轨迹。同一运单还在监控中时再次订阅算重复。 */
    SubscribeOutcome subscribe(String com, String num, String callbackUrl, String salt, String resultv2, String phone);

    /** 自动推进所有到期的运单（每个运单一次只走一步），返回推进的条数。 */
    int advanceDue();

    /**
     * 手动推进到任意状态。推进到自动序列里的状态时，自动推进（如果开着）从这个状态接着走；
     * 推进到疑难、退回、转投时自动推进关闭；签收、退签、拒签后运单结束。
     *
     * @param context 轨迹内容；为空时用这个状态的默认文案
     * @return 运单不存在或已结束时为空
     */
    Optional<AdvanceResultBO> advance(long id, TrackState target, String context);

    /** 打开或关闭自动推进。当前状态不在自动序列里（疑难、退回、转投）或运单已结束时不能打开。 */
    boolean setAutoAdvance(long id, boolean enabled);

    /** 重发推送：把当前的全量轨迹再推一次，监控状态为 updateall。@return 推送任务 ID；运单不存在或未订阅时为空 */
    Optional<Long> resend(long id);

    /** 最近更新的运单（给 JSON 接口）。 */
    List<WaybillRspDTO> recent(String keyword, int limit);

    /** 按公司与运单号查询运单 ID。 */
    Optional<Long> findId(String com, String num);

    /** 按公司与运单号查询详情（给 JSON 接口）。 */
    Optional<WaybillDetailRspDTO> findDetail(String com, String num);

    /** 按运单 ID 查询详情（给 JSON 接口）。 */
    Optional<WaybillDetailRspDTO> findDetail(long id);

    /** 最近更新的运单（给网页展示）。 */
    List<WaybillPageBO> recentForPage(String keyword, int limit);

    /** 网页右侧选中运单详情。 */
    Optional<WaybillPageDetailBO> findPageDetail(long id);
}
