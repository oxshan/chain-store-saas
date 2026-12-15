package com.chainstore.auth.internal;

import java.time.LocalDateTime;

/** 员工列表的一行（商户员工 + 账号）。 */
public class StaffRow {

    private Long id;
    private Long accountId;
    private String role;
    private Boolean allLocations;
    private String status;
    private LocalDateTime createdAt;
    private String phone;
    private String name;
    private Boolean passwordSet;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public Boolean getAllLocations() {
        return allLocations;
    }

    public void setAllLocations(Boolean allLocations) {
        this.allLocations = allLocations;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Boolean getPasswordSet() {
        return passwordSet;
    }

    public void setPasswordSet(Boolean passwordSet) {
        this.passwordSet = passwordSet;
    }
}
