package com.manacommunity.api.user.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class FamilyMemberRequest {

    @JsonAlias({"targetUserId", "residentUserId"})
    private Long userId;

    @NotBlank(message = "Family member name is required")
    @Size(max = 150, message = "Name cannot exceed 150 characters")
    private String name;

    @Size(max = 60, message = "Relation cannot exceed 60 characters")
    private String relation;

    private Integer age;

    @JsonAlias({"dateOfBirth", "date_of_birth", "birthDate"})
    @Size(max = 50, message = "Date of birth cannot exceed 50 characters")
    private String dob;

    @Size(max = 20, message = "Gender cannot exceed 20 characters")
    private String gender;

    @Size(max = 50, message = "Phone number cannot exceed 50 characters")
    private String phone;

    @Size(max = 100, message = "Email cannot exceed 100 characters")
    private String email;

    @Size(max = 20, message = "Blood group cannot exceed 20 characters")
    private String bloodGroup;

    @Size(max = 100, message = "Gothram cannot exceed 100 characters")
    private String gothram;

    @Size(max = 100, message = "Gothram cannot exceed 100 characters")
    private String gotram;

    private Boolean emergencyContact;
    private Boolean isDevotee;

    @Size(max = 2048, message = "Avatar/photo URL cannot exceed 2048 characters")
    private String avatar;

    @JsonAlias({"photo_url", "avatarUrl"})
    @Size(max = 2048, message = "Photo URL cannot exceed 2048 characters")
    private String photoUrl;

    private String notes;

    @Size(max = 30, message = "Status cannot exceed 30 characters")
    private String status;

    public String getEffectiveDob() {
        if (dob != null && !dob.isBlank()) return dob.trim();
        return null;
    }

    public String getEffectiveGothram() {
        if (gothram != null && !gothram.isBlank()) return gothram.trim();
        if (gotram != null && !gotram.isBlank()) return gotram.trim();
        return null;
    }

    public boolean hasAvatarUpdate() {
        return photoUrl != null || avatar != null;
    }

    public String getEffectiveAvatar() {
        if (photoUrl != null) {
            if (!photoUrl.isBlank()) return photoUrl.trim();
            if (avatar != null && !avatar.isBlank()) return avatar.trim();
            return "";
        }
        return avatar != null ? avatar.trim() : null;
    }
}
