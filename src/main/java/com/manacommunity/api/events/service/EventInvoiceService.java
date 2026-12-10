package com.manacommunity.api.events.service;

import com.manacommunity.api.cfbos.accounting.dto.FinancialPostingCommand;
import com.manacommunity.api.cfbos.accounting.event.FinancialPostingEvent;
import com.manacommunity.api.cfbos.shared.enums.SourceModule;
import com.manacommunity.api.events.dto.EventInvoiceRequest;
import com.manacommunity.api.events.dto.EventInvoiceResponse;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventInvoice;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventInvoiceRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
@RequiredArgsConstructor
public class EventInvoiceService {

    private final EventInvoiceRepository invoiceRepo;
    private final EventCommunityRepository eventRepo;

    @Autowired(required = false)
    private ApplicationEventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public List<EventInvoiceResponse> getByEvent(Long eventId) {
        return invoiceRepo.findByEventIdOrderByCreatedAtDesc(eventId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<EventInvoiceResponse> getByCommunity(Long communityId) {
        return invoiceRepo.findByCommunityIdOrderByCreatedAtDesc(communityId)
                .stream().map(this::toResponse).toList();
    }

    @Transactional
    public EventInvoiceResponse create(EventInvoiceRequest req, AppUser user, Community community) {
        EventCommunity event = eventRepo.findById(req.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event", req.getEventId()));

        BigDecimal amount = req.getAmount() != null ? req.getAmount() : BigDecimal.ZERO;
        BigDecimal tax = req.getTaxAmount() != null ? req.getTaxAmount() : BigDecimal.ZERO;
        BigDecimal total = req.getTotalAmount() != null ? req.getTotalAmount() : amount.add(tax);

        EventInvoice invoice = EventInvoice.builder()
                .event(event)
                .community(community)
                .createdBy(user)
                .invoiceNumber(req.getInvoiceNumber())
                .vendorName(req.getVendorName())
                .invoiceDate(parseDate(req.getInvoiceDate()))
                .dueDate(parseDate(req.getDueDate()))
                .amount(amount)
                .taxAmount(tax)
                .totalAmount(total)
                .category(req.getCategory() != null ? req.getCategory() : "OTHER")
                .status(req.getStatus() != null ? req.getStatus() : "PENDING")
                .invoiceUrl(req.getInvoiceUrl())
                .fileId(req.getFileId())
                .notes(req.getNotes())
                .build();

        EventInvoice saved = invoiceRepo.save(invoice);
        publishInvoicePostings(saved);
        return toResponse(saved);
    }

    @Transactional
    public EventInvoiceResponse update(Long id, EventInvoiceRequest req) {
        EventInvoice inv = invoiceRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", id));

        BigDecimal amount = req.getAmount() != null ? req.getAmount() : inv.getAmount();
        BigDecimal tax = req.getTaxAmount() != null ? req.getTaxAmount() : inv.getTaxAmount();
        BigDecimal total = req.getTotalAmount() != null ? req.getTotalAmount() : amount.add(tax);

        inv.setInvoiceNumber(req.getInvoiceNumber());
        inv.setVendorName(req.getVendorName());
        inv.setInvoiceDate(parseDate(req.getInvoiceDate()));
        inv.setDueDate(parseDate(req.getDueDate()));
        inv.setAmount(amount);
        inv.setTaxAmount(tax);
        inv.setTotalAmount(total);
        inv.setCategory(req.getCategory() != null ? req.getCategory() : inv.getCategory());
        inv.setStatus(req.getStatus() != null ? req.getStatus() : inv.getStatus());
        inv.setInvoiceUrl(req.getInvoiceUrl());
        inv.setFileId(req.getFileId());
        inv.setNotes(req.getNotes());

        EventInvoice saved = invoiceRepo.save(inv);
        publishInvoicePostings(saved);
        return toResponse(saved);
    }

    @Transactional
    public EventInvoiceResponse updateStatus(Long id, String status) {
        EventInvoice inv = invoiceRepo.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Invoice", id));
        inv.setStatus(status);
        EventInvoice saved = invoiceRepo.save(inv);
        publishInvoicePostings(saved);
        return toResponse(saved);
    }

    private void publishInvoicePostings(EventInvoice inv) {
        Long communityId = inv.getCommunity() != null ? inv.getCommunity().getId()
                : (inv.getEvent() != null && inv.getEvent().getCommunity() != null
                        ? inv.getEvent().getCommunity().getId() : null);
        if (eventPublisher == null || communityId == null || inv.getId() == null
                || inv.getTotalAmount() == null || inv.getTotalAmount().signum() <= 0) {
            return;
        }
        BigDecimal total = inv.getTotalAmount();
        BigDecimal tax = inv.getTaxAmount() != null && inv.getTaxAmount().signum() > 0
                ? inv.getTaxAmount() : BigDecimal.ZERO;
        BigDecimal base = total.subtract(tax);
        if (base.signum() < 0) {
            base = total;
            tax = BigDecimal.ZERO;
        }
        String label = inv.getInvoiceNumber() != null && !inv.getInvoiceNumber().isBlank()
                ? inv.getInvoiceNumber() : inv.getVendorName();

        if (!"CANCELLED".equalsIgnoreCase(inv.getStatus()) && !"VOID".equalsIgnoreCase(inv.getStatus())) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(communityId)
                    .sourceModule(SourceModule.EVENTS)
                    .sourceDocumentType("EVENT_INVOICE_ISSUED")
                    .sourceDocumentId(inv.getId())
                    .postingType(FinancialPostingCommand.PostingType.PAYABLE_INVOICE_ISSUED)
                    .baseAmount(base)
                    .taxAmount(tax)
                    .entryDate(inv.getInvoiceDate() != null ? inv.getInvoiceDate() : LocalDate.now())
                    .narration("Event invoice: " + label)
                    .build()));
        }

        if ("PAID".equalsIgnoreCase(inv.getStatus())) {
            eventPublisher.publishEvent(new FinancialPostingEvent(FinancialPostingCommand.builder()
                    .communityId(communityId)
                    .sourceModule(SourceModule.EVENTS)
                    .sourceDocumentType("EVENT_INVOICE_PAID")
                    .sourceDocumentId(inv.getId())
                    .postingType(FinancialPostingCommand.PostingType.PAYABLE_INVOICE_PAID)
                    .baseAmount(total)
                    .entryDate(LocalDate.now())
                    .narration("Event invoice paid: " + label)
                    .build()));
        }
    }

    @Transactional
    public void delete(Long id) {
        invoiceRepo.deleteById(id);
    }

    private EventInvoiceResponse toResponse(EventInvoice inv) {
        DateTimeFormatter fmt = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        return EventInvoiceResponse.builder()
                .id(inv.getId())
                .eventId(inv.getEvent().getId())
                .eventTitle(inv.getEvent().getTitle())
                .invoiceNumber(inv.getInvoiceNumber())
                .vendorName(inv.getVendorName())
                .invoiceDate(inv.getInvoiceDate() != null ? inv.getInvoiceDate().toString() : null)
                .dueDate(inv.getDueDate() != null ? inv.getDueDate().toString() : null)
                .amount(inv.getAmount())
                .taxAmount(inv.getTaxAmount())
                .totalAmount(inv.getTotalAmount())
                .category(inv.getCategory())
                .status(inv.getStatus())
                .invoiceUrl(inv.getInvoiceUrl())
                .fileId(inv.getFileId())
                .notes(inv.getNotes())
                .createdByName(inv.getCreatedBy() != null ? inv.getCreatedBy().getFullName() : null)
                .createdAt(inv.getCreatedAt() != null ? inv.getCreatedAt().format(fmt) : null)
                .updatedAt(inv.getUpdatedAt() != null ? inv.getUpdatedAt().format(fmt) : null)
                .build();
    }

    private LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        return LocalDate.parse(s);
    }

    /** The society an event invoice belongs to; empty if there is no such invoice. */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public java.util.Optional<Long> communityOf(Long invoiceId) {
        return invoiceRepo.findById(invoiceId).map(inv -> inv.getCommunity() != null ? inv.getCommunity().getId()
                : inv.getEvent() != null && inv.getEvent().getCommunity() != null
                        ? inv.getEvent().getCommunity().getId() : null);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public java.util.Optional<Long> communityOfEvent(Long eventId) {
        return eventRepo.findById(eventId).map(e -> e.getCommunity() == null ? null : e.getCommunity().getId());
    }
}
