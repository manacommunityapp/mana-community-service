package com.manacommunity.api.wellness.dto;

import java.util.List;

/** Something the member typed that is not in the food list, with the closest names that are. */
public record UnknownFoodDto(String text, List<String> similar) {
}
