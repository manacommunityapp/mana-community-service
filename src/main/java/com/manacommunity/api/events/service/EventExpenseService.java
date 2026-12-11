package com.manacommunity.api.events.service;

import com.manacommunity.api.security.AccessRules;
import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.events.dto.EventExpenseRequest;
import com.manacommunity.api.events.dto.EventExpenseResponse;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventExpense;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventExpenseRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
@RequiredArgsConstructor
public class EventExpenseService {

    private final EventExpenseRepository expenseRepo;
    private final EventCommunityRepository eventRepo;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public List<EventExpenseResponse> getByEvent(Long eventId) {
        return expenseRepo.findByEventIdOrderByExpenseDateDesc(eventId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<EventExpenseResponse> getByCommunity(Long communityId) {
        return expenseRepo.findByCommunityIdOrderByCreatedAtDesc(communityId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional
    public EventExpenseResponse create(EventExpenseRequest req, AppUser user, Community community) {
        EventCommunity event = eventRepo.findById(req.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event", req.getEventId()));

        EventExpense expense = EventExpense.builder()
                .event(event)
                .description(req.getDescription())
                .category(req.getCategory())
                .amount(req.getAmount())
                .vendorName(req.getVendorName())
                .receiptUrl(req.getReceiptUrl())
                .expenseDate(req.getExpenseDate() != null ? LocalDate.parse(req.getExpenseDate()) : null)
                .expenseStatus(parseEnumOrDefault(EventExpense.ExpenseStatus.class, req.getStatus(), EventExpense.ExpenseStatus.PENDING))
                .fundingSource(req.getFundingSource() != null && !req.getFundingSource().isBlank() ? req.getFundingSource().trim().toUpperCase() : "SOCIETY_FUNDED")
                .kittyEventId(req.getKittyEventId())
                .community(community)
                .createdBy(user)
                .build();
        EventExpense saved = expenseRepo.save(expense);
        publishExpensePostings(saved);
        return toResponse(saved);
    }

    @Transactional
    public EventExpenseResponse update(Long id, EventExpenseRequest req) {
        EventExpense e = expenseRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Expense", id));
        requireOwn(e);
        e.setDescription(req.getDescription());
        e.setCategory(req.getCategory());
        e.setAmount(req.getAmount());
        e.setVendorName(req.getVendorName());
        e.setReceiptUrl(req.getReceiptUrl());
        e.setExpenseDate(req.getExpenseDate() != null ? LocalDate.parse(req.getExpenseDate()) : null);
        e.setExpenseStatus(parseEnumOrDefault(EventExpense.ExpenseStatus.class, req.getStatus(), e.getExpenseStatus() != null ? e.getExpenseStatus() : EventExpense.ExpenseStatus.PENDING));
        if (req.getFundingSource() != null && !req.getFundingSource().isBlank()) {
            e.setFundingSource(req.getFundingSource().trim().toUpperCase());
        }
        if (req.getKittyEventId() != null) {
            e.setKittyEventId(req.getKittyEventId());
        }
        EventExpense saved = expenseRepo.save(e);
        publishExpensePostings(saved);
        return toResponse(saved);
    }

    private void publishExpensePostings(EventExpense e) {
        if ("MEMBER_POOLED".equalsIgnoreCase(e.getFundingSource())) {
            return;
        }
        Long communityId = e.getCommunity() != null ? e.getCommunity().getId()
                : (e.getEvent() != null && e.getEvent().getCommunity() != null
                        ? e.getEvent().getCommunity().getId() : null);
        if (eventPublisher == null || communityId == null || e.getId() == null
                || e.getAmount() == null || e.getAmount() <= 0) {
            return;
        }
        EventExpense.ExpenseStatus st = e.getExpenseStatus();
        if (st != EventExpense.ExpenseStatus.APPROVED && st != EventExpense.ExpenseStatus.PAID) {
            return;
        }
        BigDecimal amount = BigDecimal.valueOf(e.getAmount()).setScale(2, RoundingMode.HALF_UP);
        LocalDate entryDate = e.getExpenseDate() != null ? e.getExpenseDate() : LocalDate.now();
        String desc = e.getDescription() != null ? e.getDescription() : ("Expense #" + e.getId());

        eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                .communityId(communityId)
                .sourceModule(SourceModule.EVENTS)
                .sourceDocumentType("EVENT_EXPENSE_APPROVED")
                .sourceDocumentId(e.getId())
                .postingType(FinancialPostingCommand.PostingType.EXPENSE_INCURRED)
                .baseAmount(amount)
                .entryDate(entryDate)
                .narration("Event expense: " + desc)
                .build()));

        if (st == EventExpense.ExpenseStatus.PAID) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(communityId)
                    .sourceModule(SourceModule.EVENTS)
                    .sourceDocumentType("EVENT_EXPENSE_PAID")
                    .sourceDocumentId(e.getId())
                    .postingType(FinancialPostingCommand.PostingType.EXPENSE_PAID)
                    .baseAmount(amount)
                    .entryDate(entryDate)
                    .narration("Event expense paid: " + desc)
                    .build()));
        }
    }

    @Transactional
    public void delete(Long id) {
        expenseRepo.findById(id).ifPresent(expense -> requireOwn(expense));
        expenseRepo.deleteById(id);
    }

    private EventExpenseResponse toResponse(EventExpense e) {
        return EventExpenseResponse.builder()
                .id(e.getId())
                .eventId(e.getEvent().getId())
                .eventTitle(e.getEvent().getTitle())
                .description(e.getDescription())
                .category(e.getCategory())
                .amount(e.getAmount())
                .vendorName(e.getVendorName())
                .receiptUrl(e.getReceiptUrl())
                .expenseDate(e.getExpenseDate() != null ? e.getExpenseDate().toString() : null)
                .status(e.getExpenseStatus() != null ? e.getExpenseStatus().name() : e.getStatus())
                .fundingSource(e.getFundingSource())
                .kittyEventId(e.getKittyEventId())
                .createdByName(e.getCreatedBy() != null ? e.getCreatedBy().getFullName() : e.getCreatedByName())
                .createdAt(e.getCreatedAt() != null ? e.getCreatedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : null)
                .build();
    }

    private <E extends Enum<E>> E parseEnumOrDefault(Class<E> enumClass, String value, E def) {
        if (value == null || value.isBlank()) return def;
        try { return Enum.valueOf(enumClass, value); }
        catch (IllegalArgumentException e) { return def; }
    }

    private static void requireOwn(EventExpense record) {
        Long society = record.getCommunity() != null ? record.getCommunity().getId()
                : record.getEvent() != null && record.getEvent().getCommunity() != null
                        ? record.getEvent().getCommunity().getId() : null;
        AccessRules.requireCallersSociety(society, "Expense");
    }
}
