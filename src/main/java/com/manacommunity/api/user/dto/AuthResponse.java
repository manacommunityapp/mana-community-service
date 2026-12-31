package com.manacommunity.api.user.dto;

import java.util.List;

public class AuthResponse {
    private String userId;
    private String message;
    private String token; // short-lived JWT access token
    private String refreshToken; // long-lived JWT refresh token (exchanged at /api/auth/refresh)

    // User details for frontend context
    private String fullName;
    private String email;
    private String role;
    private List<String> roles;
    private List<String> permissions;
    private Long communityId;
    private Long towerId;
    private Long flatId;
    private String tower;
    private String block;
    private String flatNo;
    private java.time.LocalDate dateOfBirth;
    private java.util.List<String> enabledModules;
    private String occupancyStatus;
    private String userType;
    private String residentType;

    public AuthResponse() {
    }

    public AuthResponse(String userId, String message, String token) {
        this.userId = userId;
        this.message = message;
        this.token = token;
    }

    public AuthResponse(String userId, String message, String token, String fullName, String email, String role, Long communityId, java.time.LocalDate dateOfBirth) {
        this.userId = userId;
        this.message = message;
        this.token = token;
        this.fullName = fullName;
        this.email = email;
        this.role = role;
        this.communityId = communityId;
        this.dateOfBirth = dateOfBirth;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getRefreshToken() { return refreshToken; }
    public void setRefreshToken(String refreshToken) { this.refreshToken = refreshToken; }

    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }

    public List<String> getRoles() { return roles; }
    public void setRoles(List<String> roles) { this.roles = roles; }

    public List<String> getPermissions() { return permissions; }
    public void setPermissions(List<String> permissions) { this.permissions = permissions; }

    public Long getCommunityId() { return communityId; }
    public void setCommunityId(Long communityId) { this.communityId = communityId; }

    public Long getTowerId() { return towerId; }
    public void setTowerId(Long towerId) { this.towerId = towerId; }

    public Long getFlatId() { return flatId; }
    public void setFlatId(Long flatId) { this.flatId = flatId; }

    public String getTower() { return tower; }
    public void setTower(String tower) { this.tower = tower; }

    public String getBlock() { return block; }
    public void setBlock(String block) { this.block = block; }

    public String getFlatNo() { return flatNo; }
    public void setFlatNo(String flatNo) { this.flatNo = flatNo; }

    public java.time.LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(java.time.LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }

    public java.util.List<String> getEnabledModules() { return enabledModules; }
    public void setEnabledModules(java.util.List<String> enabledModules) { this.enabledModules = enabledModules; }

    public String getOccupancyStatus() { return occupancyStatus; }
    public void setOccupancyStatus(String occupancyStatus) { this.occupancyStatus = occupancyStatus; }

    public String getUserType() { return userType; }
    public void setUserType(String userType) { this.userType = userType; }

    public String getResidentType() { return residentType; }
    public void setResidentType(String residentType) { this.residentType = residentType; }
}
