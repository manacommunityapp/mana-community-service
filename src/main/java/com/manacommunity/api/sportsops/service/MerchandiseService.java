package com.manacommunity.api.sportsops.service;

import com.manacommunity.api.sportsops.entity.MerchandiseOrder;
import com.manacommunity.api.sportsops.entity.TournamentMerchandise;
import com.manacommunity.api.sportsops.repository.MerchandiseOrderRepository;
import com.manacommunity.api.sportsops.repository.TournamentMerchandiseRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
public class MerchandiseService {
    private final TournamentMerchandiseRepository itemRepo;
    private final MerchandiseOrderRepository orderRepo;

    public List<TournamentMerchandise> getItems(Long tournamentId) {
        return itemRepo.findByTournamentIdAndIsAvailableTrue(tournamentId);
    }

    public List<TournamentMerchandise> getItems(Long communityId, Long tournamentId) {
        return itemRepo.findByTournamentIdAndIsAvailableTrue(tournamentId).stream()
            .filter(i -> i.getCommunityId() == null || java.util.Objects.equals(i.getCommunityId(), communityId))
            .toList();
    }

    public List<TournamentMerchandise> getAvailableForCommunity(Long communityId) {
        if (communityId == null) {
            return List.of();
        }
        return itemRepo.findByCommunityIdAndIsAvailableTrue(communityId);
    }

    @Transactional
    public TournamentMerchandise addItem(TournamentMerchandise item) {
        return itemRepo.save(item);
    }

    @Transactional
    public MerchandiseOrder placeOrder(Long merchandiseId, Long userId, Long communityId, int qty) {
        if (qty <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        TournamentMerchandise item = itemRepo.findById(merchandiseId)
            .orElseThrow(() -> new IllegalArgumentException("Merchandise not found"));
        if (item.getCommunityId() != null && !java.util.Objects.equals(item.getCommunityId(), communityId)) {
            throw new IllegalArgumentException("Merchandise not found in active community");
        }
        if (!Boolean.TRUE.equals(item.getIsAvailable())) throw new IllegalStateException("Item not available");
        if (item.getStockQty() < qty) throw new IllegalStateException("Insufficient stock");
        item.setStockQty(item.getStockQty() - qty);
        if (item.getStockQty() == 0) item.setIsAvailable(false);
        itemRepo.save(item);

        BigDecimal total = item.getPrice().multiply(BigDecimal.valueOf(qty));
        MerchandiseOrder order = MerchandiseOrder.builder()
            .communityId(communityId)
            .merchandiseId(merchandiseId)
            .userId(userId)
            .quantity(qty)
            .unitPrice(item.getPrice())
            .totalAmount(total)
            .build();
        return orderRepo.save(order);
    }

    public List<MerchandiseOrder> getOrdersForUser(Long userId) {
        return orderRepo.findByUserId(userId);
    }
}
