package com.chainstore.auth.service;

import com.chainstore.auth.dto.MeContextRspDTO;
import com.chainstore.auth.dto.MerchantOptionRspDTO;
import com.chainstore.auth.dto.MerchantSessionRspDTO;
import com.chainstore.auth.dto.PasswordChangeReqDTO;
import com.chainstore.auth.dto.StaffLoginRspDTO;
import com.chainstore.common.security.LoginUser;
import java.util.List;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * 商户后台登录（F2）。两步：
 * <ol>
 *   <li>手机号 + 密码，或手机号 + 短信验证码 → 列出该账号所属的商户，并给一个 10 分钟有效的选择凭证；
 *       只属于一个可进入的商户时直接签发 token；</li>
 *   <li>用凭证选择商户 → 签发该商户的 token（含 merchantId、员工 ID、角色）。</li>
 * </ol>
 * 入驻审核通过时创建的老板账号没有密码，只能先用验证码登录，再设置密码。
 * 套餐到期的商户可以登录（提示续期）；被平台停用的商户不能进入。
 */
public interface StaffAuthService {

    /** 账号不存在、未设置密码、密码错误统一抛 121002；同一手机号 15 分钟内输错 5 次锁定（121003）。 */
    StaffLoginRspDTO loginByPassword(String phone, String password);

    /** 发送登录验证码。手机号不是员工账号（或已停用）时不发送，但返回同样的结果，不暴露手机号是否注册。 */
    int sendLoginCode(String phone, String clientIp);

    StaffLoginRspDTO loginBySms(String phone, String code);

    MerchantSessionRspDTO selectMerchant(String ticket, long merchantId);

    /** 已登录时切换到同一账号的另一个商户：签发新商户的 token，当前 token 作废。 */
    MerchantSessionRspDTO switchMerchant(Jwt current, long merchantId);

    List<MerchantOptionRspDTO> myMerchants();

    /** 签发新 token，当前 token 作废。 */
    MerchantSessionRspDTO refresh(LoginUser user, Jwt current);

    void logout(Jwt current);

    /**
     * 修改密码；账号还没有密码时（老板首次登录）不需要原密码。成功后该账号在所有商户的其他 token 全部作废，
     * 返回给当前会话的新 token。
     */
    MerchantSessionRspDTO changePassword(LoginUser user, PasswordChangeReqDTO request);

    MeContextRspDTO context(LoginUser user);
}
