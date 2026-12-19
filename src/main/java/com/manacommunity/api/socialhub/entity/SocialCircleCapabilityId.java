package com.manacommunity.api.socialhub.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class SocialCircleCapabilityId implements Serializable {
    private Long circleId;
    private String capabilityCode;
}
