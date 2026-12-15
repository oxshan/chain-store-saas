package com.chainstore.auth.internal.customer;

import com.chainstore.common.region.RegionService.RegionPath;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 顾客登录、资料、收货地址接口的请求与响应。 */
public final class CustomerDtos {

    /** 中国大陆手机号 */
    static final String PHONE_REGEX = "^1[3-9]\\d{9}$";

    private CustomerDtos() {
    }

    public record SendSmsCodeRequest(
            @Schema(description = "手机号", example = "13800138000")
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = "手机号格式不正确") String phone,
            @Schema(description = "场景") @NotNull(message = "场景不能为空") SmsScene scene) {
    }

    public record SendSmsCodeResponse(
            @Schema(description = "多少秒后可以再次获取") int retryAfterSeconds) {
    }

    public record LoginBySmsRequest(
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = "手机号格式不正确") String phone,
            @Schema(description = "6 位验证码")
            @NotBlank(message = "请输入验证码") @Pattern(regexp = "^\\d{6}$", message = "验证码是 6 位数字") String code) {
    }

    public record LoginResponse(
            @Schema(description = "顾客 token；与商户无关，在所有店铺通用") String token,
            CustomerView customer) {
    }

    public record CustomerView(
            Long id,
            @Schema(description = "脱敏手机号", example = "138****8000") String phone,
            String nickname,
            @Schema(description = "头像对象 key；未设置为 null") String avatarKey) {

        static CustomerView of(Customer customer) {
            return new CustomerView(customer.getId(), maskPhone(customer.getPhone()), customer.getNickname(), customer.getAvatarKey());
        }
    }

    public record UpdateProfileRequest(
            @NotBlank(message = "请输入昵称") @Size(max = 20, message = "昵称最多 20 个字") String nickname,
            @Schema(description = "头像对象 key；null 表示不设置头像")
            @Size(max = 255, message = "头像 key 过长")
            @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9/_.-]*$", message = "头像 key 格式不正确") String avatarKey) {
    }

    public record AddressRequest(
            @NotBlank(message = "请输入收货人") @Size(max = 30, message = "收货人最多 30 个字") String receiverName,
            @NotBlank(message = "请输入手机号") @Pattern(regexp = PHONE_REGEX, message = "手机号格式不正确") String receiverPhone,
            @NotBlank(message = "请选择所在地区") @Size(max = 12, message = "省编码不正确") String provinceCode,
            @NotBlank(message = "请选择所在地区") @Size(max = 12, message = "市编码不正确") String cityCode,
            @Schema(description = "区县编码；不设区的市（东莞、中山、儋州）传 null")
            @Size(max = 12, message = "区编码不正确") String districtCode,
            @NotBlank(message = "请输入详细地址") @Size(max = 120, message = "详细地址最多 120 个字") String detail,
            @Schema(description = "是否设为默认地址；不传按 false") Boolean isDefault) {
    }

    public record AddressView(
            Long id,
            String receiverName,
            String receiverPhone,
            String provinceCode,
            String provinceName,
            String cityCode,
            String cityName,
            String districtCode,
            String districtName,
            String detail,
            boolean isDefault) {

        static AddressView of(CustomerAddress address, RegionPath regions) {
            return new AddressView(address.getId(), address.getReceiverName(), address.getReceiverPhone(),
                    address.getProvinceCode(), regions == null ? null : regions.province().name(),
                    address.getCityCode(), regions == null ? null : regions.city().name(),
                    address.getDistrictCode(), regions == null || regions.district() == null ? null : regions.district().name(),
                    address.getDetail(), Boolean.TRUE.equals(address.getIsDefault()));
        }
    }

    /** 138****8000：保留前 3 后 4。 */
    static String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) {
            return "****";
        }
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
