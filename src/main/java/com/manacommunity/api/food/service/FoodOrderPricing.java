package com.manacommunity.api.food.service;

import com.manacommunity.api.exception.InvalidInputException;
import com.manacommunity.api.food.entity.FoodHomeChefMenu;
import com.manacommunity.api.food.entity.FoodMenuItem;
import com.manacommunity.api.food.entity.FoodOrder;
import com.manacommunity.api.food.repository.FoodHomeChefMenuRepository;
import com.manacommunity.api.food.repository.FoodMenuItemAddonRepository;
import com.manacommunity.api.food.repository.FoodMenuItemRepository;
import com.manacommunity.api.food.repository.FoodMenuItemVariantRepository;
import com.manacommunity.api.model.Community;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Prices the lines of a food order from the provider's menu. Nothing the app says about money is
 * used; a line that matches no priced menu entry is refused.
 */
@Component
@RequiredArgsConstructor
public class FoodOrderPricing {

    private static final int MAX_QUANTITY = 100;
    private static final int MAX_LINES = 100;

    private final FoodMenuItemRepository menuItems;
    private final FoodMenuItemVariantRepository variants;
    private final FoodMenuItemAddonRepository addons;
    private final FoodHomeChefMenuRepository chefMenu;

    public record Line(Long itemId, String name, int quantity, BigDecimal unitPrice, BigDecimal total,
                       String variantName, Boolean veg, String instructions) {
    }

    public List<Line> price(FoodOrder.ProviderType type, Long providerId, Long communityId, Object requested) {
        if (!(requested instanceof List<?> list) || list.isEmpty() || list.size() > MAX_LINES) {
            throw new InvalidInputException("An order needs between 1 and " + MAX_LINES + " items.");
        }
        if (type == null || providerId == null) {
            throw new InvalidInputException("providerType and providerId are required.");
        }
        List<Line> lines = new ArrayList<>();
        for (Object entry : list) {
            if (!(entry instanceof Map<?, ?> item)) {
                throw new InvalidInputException("Each order item must be an object.");
            }
            lines.add(switch (type) {
                case RESTAURANT -> restaurantLine(providerId, communityId, item);
                case HOME_CHEF -> homeChefLine(providerId, communityId, item);
                case CLOUD_KITCHEN -> throw new InvalidInputException(
                        "Cloud kitchen items have no price on record and cannot be ordered here yet.");
            });
        }
        return lines;
    }

    private Line restaurantLine(Long restaurantId, Long communityId, Map<?, ?> item) {
        Long itemId = id(item.get("itemId"));
        FoodMenuItem menu = (itemId == null ? java.util.Optional.<FoodMenuItem>empty() : menuItems.findById(itemId))
                .filter(m -> m.getRestaurant() != null && restaurantId.equals(m.getRestaurant().getId()))
                .filter(m -> in(m.getCommunity(), communityId))
                .filter(m -> !Boolean.FALSE.equals(m.getIsAvailable()))
                .orElseThrow(() -> unavailable(item));
        BigDecimal unit = menu.getDiscountedPrice() != null ? menu.getDiscountedPrice() : menu.getPrice();

        String variantName = text(item.get("variantName"));
        if (variantName != null) {
            unit = variants.findByItemId(menu.getId()).stream()
                    .filter(v -> variantName.equalsIgnoreCase(v.getVariantName()))
                    .findFirst()
                    .orElseThrow(() -> new InvalidInputException("No option '" + variantName + "' for " + menu.getName()))
                    .getPrice();
        }
        if (item.get("addons") instanceof List<?> chosen) {
            for (Object entry : chosen) {
                if (!(entry instanceof Map<?, ?> addon)) {
                    throw new InvalidInputException("Each add-on must be an object.");
                }
                String name = text(addon.get("addonName"));
                var record = addons.findByItemId(menu.getId()).stream()
                        .filter(a -> name != null && name.equalsIgnoreCase(a.getAddonName()))
                        .findFirst()
                        .orElseThrow(() -> new InvalidInputException("No add-on '" + name + "' for " + menu.getName()));
                int times = quantity(addon.get("quantity"),
                        record.getMaxQuantity() != null ? record.getMaxQuantity() : MAX_QUANTITY);
                unit = unit.add(record.getPrice().multiply(BigDecimal.valueOf(times)));
            }
        }
        return line(menu.getId(), menu.getName(), unit, variantName, menu.getIsVeg(), item, MAX_QUANTITY);
    }

    private Line homeChefLine(Long chefId, Long communityId, Map<?, ?> item) {
        Long itemId = id(item.get("itemId"));
        // Older app builds send only the dish name; it still has to match one dish on this chef's menu.
        List<FoodHomeChefMenu> matches = chefMenu.findByChefIdAndActive(chefId, true).stream()
                .filter(m -> in(m.getCommunity(), communityId))
                .filter(m -> itemId != null ? itemId.equals(m.getId())
                        : m.getName().equalsIgnoreCase(String.valueOf(text(item.get("name")))))
                .toList();
        if (matches.size() != 1) {
            throw unavailable(item);
        }
        FoodHomeChefMenu dish = matches.get(0);
        return line(dish.getId(), dish.getName(), dish.getPrice(), null, dish.getIsVeg(), item,
                dish.getMaxQuantity() != null ? dish.getMaxQuantity() : MAX_QUANTITY);
    }

    private static Line line(Long itemId, String name, BigDecimal unit, String variantName, Boolean veg,
                             Map<?, ?> item, int most) {
        if (unit == null || unit.signum() < 0) {
            throw new InvalidInputException(name + " has no price on the menu.");
        }
        int quantity = quantity(item.get("quantity") != null ? item.get("quantity") : item.get("qty"), most);
        return new Line(itemId, name, quantity, unit, unit.multiply(BigDecimal.valueOf(quantity)), variantName, veg,
                text(item.get("specialInstructions")));
    }

    private static int quantity(Object raw, int most) {
        if (raw == null) {
            return 1;
        }
        try {
            int value = new BigDecimal(raw.toString()).intValueExact();
            if (value >= 1 && value <= most) {
                return value;
            }
        } catch (NumberFormatException | ArithmeticException e) {
            // reported below
        }
        throw new InvalidInputException("Quantity must be a whole number from 1 to " + most + ".");
    }

    private static Long id(Object raw) {
        try {
            return raw == null ? null : Long.valueOf(raw.toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String text(Object raw) {
        return raw == null || raw.toString().isBlank() ? null : raw.toString().trim();
    }

    private static boolean in(Community community, Long communityId) {
        return community != null && community.getId().equals(communityId);
    }

    private static InvalidInputException unavailable(Map<?, ?> item) {
        Object label = item.get("name") != null ? item.get("name")
                : item.get("itemName") != null ? item.get("itemName") : item.get("itemId");
        return new InvalidInputException("'" + label + "' is not available on this menu.");
    }
}
