package com.chainstore.auth.service.impl;

import com.chainstore.auth.api.AuthErrorCode;
import com.chainstore.auth.api.CustomerLoggedInShop;
import com.chainstore.auth.convert.CustomerConvert;
import com.chainstore.auth.dto.CustomerLoginRspDTO;
import com.chainstore.auth.dto.CustomerProfileUpdateReqDTO;
import com.chainstore.auth.dto.CustomerRspDTO;
import com.chainstore.auth.enums.CustomerStatus;
import com.chainstore.auth.enums.SmsScene;
import com.chainstore.auth.mapper.CustomerMapper;
import com.chainstore.auth.model.Customer;
import com.chainstore.auth.service.CustomerService;
import com.chainstore.auth.service.VerificationCodeService;
import com.chainstore.common.error.BizException;
import com.chainstore.common.error.CommonErrorCode;
import com.chainstore.common.id.SnowflakeIdGenerator;
import com.chainstore.common.mq.MqOutbox;
import com.chainstore.common.security.LoginUser;
import com.chainstore.common.security.TokenService;
import com.chainstore.common.tenant.MerchantContext;
import com.chainstore.platform.api.ShopRef;
import java.time.Clock;
import java.time.LocalDateTime;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 顾客：验证码登录（不存在则注册）、资料。顾客是平台级的，与商户无关。 */
@Service
public class CustomerServiceImpl implements CustomerService {

    private final CustomerMapper mapper;
    private final VerificationCodeService codes;
    private final TokenService tokens;
    private final MqOutbox outbox;
    private final SnowflakeIdGenerator ids;
    private final TransactionTemplate tx;
    private final Clock clock;

    public CustomerServiceImpl(CustomerMapper mapper, VerificationCodeService codes, TokenService tokens,
            MqOutbox outbox, SnowflakeIdGenerator ids, TransactionTemplate tx, Clock clock) {
        this.mapper = mapper;
        this.codes = codes;
        this.tokens = tokens;
        this.outbox = outbox;
        this.ids = ids;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * 验证码登录。手机号没注册过就注册；登录成功后发出 {@link CustomerLoggedInShop}（商户 = 当前店铺）。
     * 返回的 token 不含商户信息，在所有店铺通用。
     */
    @Override
    public CustomerLoginRspDTO loginBySms(ShopRef shop, String phone, String code) {
        if (!codes.verify(SmsScene.LOGIN, phone, code)) {
            throw new BizException(AuthErrorCode.SMS_CODE_INVALID);
        }
        Customer customer = findOrRegister(phone);
        if (customer.getStatus() != CustomerStatus.ACTIVE) {
            throw new BizException(AuthErrorCode.CUSTOMER_DISABLED);
        }
        long customerId = customer.getId();
        // 事件与商户有关：在店铺的商户上下文里写本地消息表（merchant_id 取自上下文）
        MerchantContext.runAs(shop.merchantId(), () -> tx.executeWithoutResult(status -> outbox.publish(
                CustomerLoggedInShop.TOPIC, null, CustomerLoggedInShop.TOPIC + ":" + ids.nextId(),
                new CustomerLoggedInShop(customerId, shop.merchantId()))));
        return new CustomerLoginRspDTO(tokens.issue(LoginUser.customer(customerId)), CustomerConvert.toCustomer(customer));
    }

    /**
     * 按手机号查顾客，没有就注册。不在事务里执行：并发注册时靠唯一索引 uk_phone 兜底，
     * 输的一方捕获 {@link DuplicateKeyException} 后重新查（在事务里重新查会读到旧快照）。
     */
    private Customer findOrRegister(String phone) {
        Customer existing = mapper.selectByPhone(phone);
        if (existing != null) {
            return existing;
        }
        Customer customer = new Customer();
        customer.setPhone(phone);
        customer.setNickname("用户" + phone.substring(phone.length() - 4));
        customer.setStatus(CustomerStatus.ACTIVE);
        try {
            mapper.insert(customer);
            return customer;
        } catch (DuplicateKeyException e) {
            return mapper.selectByPhone(phone);
        }
    }

    @Override
    public CustomerRspDTO profile(long customerId) {
        return CustomerConvert.toCustomer(loadActive(customerId));
    }

    @Override
    public CustomerRspDTO updateProfile(long customerId, CustomerProfileUpdateReqDTO request) {
        loadActive(customerId);
        // PUT 是整体更新：avatarKey 传 null 就是清空，所以不能用"忽略 null 字段"的 updateById
        mapper.updateProfile(customerId, request.getNickname().trim(), request.getAvatarKey(),
                LocalDateTime.now(clock), customerId);
        return CustomerConvert.toCustomer(mapper.selectById(customerId));
    }

    @Override
    public void requireActive(long customerId) {
        loadActive(customerId);
    }

    /** token 有效但账号已不存在或被停用：按登录失效处理（401），前端会回到登录页。 */
    private Customer loadActive(long customerId) {
        Customer customer = mapper.selectById(customerId);
        if (customer == null || customer.getStatus() != CustomerStatus.ACTIVE) {
            throw new BizException(CommonErrorCode.UNAUTHORIZED);
        }
        return customer;
    }
}
