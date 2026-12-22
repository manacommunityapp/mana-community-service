package com.manacommunity.api.events.leads;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.manacommunity.api.events.entity.EventBookingRegistration;
import com.manacommunity.api.events.entity.EventCommunity;
import com.manacommunity.api.events.entity.EventSponsor;
import com.manacommunity.api.events.repository.EventBookingRegistrationRepository;
import com.manacommunity.api.events.repository.EventCommunityRepository;
import com.manacommunity.api.events.repository.EventSponsorRepository;
import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.finance.service.UpiQr;
import com.manacommunity.api.model.Community;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Eventify-style extras for community events: printable attendee badges and sponsor stall leads.
 * Every call is limited to events and sponsors of the caller's own society.
 */
@Service
@RequiredArgsConstructor
public class EventOutreachService {

    public static final String STALL_PREFIX = "mana-stall:";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();

    private final EventCommunityRepository eventRepo;
    private final EventSponsorRepository sponsorRepo;
    private final EventBookingRegistrationRepository bookingRepo;
    private final EventSponsorStallCodeRepository stallCodeRepo;
    private final EventSponsorLeadRepository leadRepo;

    public record StallCode(Long sponsorId, String sponsorName, String code, String qrValue) {}

    public record LeadResult(String sponsorName, boolean sharedContact) {}

    public record LeadView(Long id, String name, String phone, boolean sharedContact, LocalDateTime createdAt) {}

    // ── shared lookups ──

    private EventCommunity event(Long eventId, Long communityId) {
        EventCommunity e = eventRepo.findById(eventId).orElseThrow(() -> new ResourceNotFoundException("Event", eventId));
        Long eventCommunity = e.getCommunity() == null ? null : e.getCommunity().getId();
        if (communityId == null || !communityId.equals(eventCommunity)) throw new ResourceNotFoundException("Event", eventId);
        return e;
    }

    private static Long communityOf(EventSponsor s) {
        Community c = s.getCommunity();
        if (c == null && s.getEvent() != null) c = s.getEvent().getCommunity();
        return c == null ? null : c.getId();
    }

    private EventSponsor sponsor(Long sponsorId, Long communityId) {
        EventSponsor s = sponsorRepo.findById(sponsorId).orElseThrow(() -> new ResourceNotFoundException("Sponsor", sponsorId));
        if (communityId == null || !communityId.equals(communityOf(s))) throw new ResourceNotFoundException("Sponsor", sponsorId);
        return s;
    }

    private static String newCode() {
        char[] c = new char[12];
        for (int i = 0; i < c.length; i++) c[i] = CODE_CHARS[RANDOM.nextInt(CODE_CHARS.length)];
        return new String(c);
    }

    // ── sponsor stall leads ──

    @Transactional
    public StallCode stallCode(Long sponsorId, Long communityId) {
        EventSponsor s = sponsor(sponsorId, communityId);
        EventSponsorStallCode code = stallCodeRepo.findById(s.getId()).orElseGet(() -> {
            EventSponsorStallCode c = new EventSponsorStallCode();
            c.setSponsorId(s.getId());
            c.setCode(newCode());
            return stallCodeRepo.saveAndFlush(c);
        });
        return new StallCode(s.getId(), s.getName(), code.getCode(), STALL_PREFIX + code.getCode());
    }

    /** The attendee scanned a stall QR. Their phone is passed on only when they chose to share it. */
    @Transactional
    public LeadResult recordLead(AppUser user, Long communityId, String scanned, boolean shareContact) {
        String raw = scanned == null ? "" : scanned.trim();
        if (raw.regionMatches(true, 0, STALL_PREFIX, 0, STALL_PREFIX.length())) raw = raw.substring(STALL_PREFIX.length());
        String code = raw.toUpperCase(Locale.ROOT);
        if (code.isEmpty()) throw new IllegalArgumentException("Scan the QR code at the sponsor's stall.");
        EventSponsorStallCode stall = stallCodeRepo.findByCode(code)
                .orElseThrow(() -> new IllegalArgumentException("This is not a stall code from your society's events."));
        EventSponsor s = sponsorRepo.findById(stall.getSponsorId())
                .orElseThrow(() -> new IllegalArgumentException("This stall is no longer listed."));
        if (communityId == null || !communityId.equals(communityOf(s))) {
            throw new IllegalArgumentException("This is not a stall code from your society's events.");
        }
        if (s.getEvent() != null && s.getEvent().getStatus() == EventCommunity.EventStatus.CANCELLED) {
            throw new IllegalStateException("This event was cancelled.");
        }
        String phone = shareContact ? user.getPhone() : null;
        String name = Optional.ofNullable(user.getName()).filter(n -> !n.isBlank()).orElse("Resident");
        EventSponsorLead lead = leadRepo.findBySponsorIdAndUserId(s.getId(), user.getId()).orElseGet(() -> EventSponsorLead.builder()
                .sponsorId(s.getId()).userId(user.getId()).communityId(communityId)
                .eventId(s.getEvent() == null ? null : s.getEvent().getId()).build());
        lead.setName(name.length() > 150 ? name.substring(0, 150) : name);
        lead.setPhone(phone);
        lead.setSharedContact(shareContact);
        try {
            leadRepo.saveAndFlush(lead);
        } catch (DataIntegrityViolationException e) {
            throw new IllegalStateException("You already visited this stall. Please try again.");
        }
        return new LeadResult(s.getName(), shareContact);
    }

    @Transactional(readOnly = true)
    public List<LeadView> leads(Long sponsorId, Long communityId) {
        sponsor(sponsorId, communityId);
        return leadRepo.findTop500BySponsorIdOrderByCreatedAtDesc(sponsorId).stream()
                .map(l -> new LeadView(l.getId(), l.getName(), l.isSharedContact() ? l.getPhone() : null, l.isSharedContact(), l.getCreatedAt()))
                .toList();
    }

    // ── badges ──

    record Badge(String name, String pass, String code) {}

    @Transactional(readOnly = true)
    public byte[] badgesPdf(Long eventId, Long communityId) {
        EventCommunity e = event(eventId, communityId);
        Map<Long, EventBookingRegistration> unique = new LinkedHashMap<>();
        List<EventBookingRegistration> all = new ArrayList<>(bookingRepo.findByMainEventIdOrderByCreatedAtDesc(eventId));
        all.addAll(bookingRepo.findByActivityId("event-" + eventId));
        all.addAll(bookingRepo.findByActivityId(String.valueOf(eventId)));
        for (EventBookingRegistration b : all) {
            if (b == null || "CANCELLED".equalsIgnoreCase(b.getStatus())) continue;
            Long bCommunity = b.getCommunity() == null ? null : b.getCommunity().getId();
            if (bCommunity != null && !bCommunity.equals(communityId)) continue;
            unique.putIfAbsent(b.getId(), b);
        }
        List<Badge> badges = unique.values().stream()
                .map(b -> new Badge(
                        Optional.ofNullable(b.getParticipantName()).filter(n -> !n.isBlank())
                                .orElse(b.getUser() != null && b.getUser().getName() != null ? b.getUser().getName() : "Guest"),
                        Optional.ofNullable(b.getPassType()).orElse(Optional.ofNullable(b.getCategory()).orElse("Attendee")),
                        b.getRegCode()))
                .sorted(Comparator.comparing(Badge::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        if (badges.isEmpty()) throw new IllegalStateException("No one has registered for this event yet.");
        return render(e.getTitle() == null ? "Event" : e.getTitle(), badges);
    }

    private static byte[] render(String title, List<Badge> badges) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 24, 24, 24, 24);
        PdfWriter.getInstance(doc, out);
        doc.open();
        Font event = FontFactory.getFont(FontFactory.HELVETICA, 9, new Color(90, 90, 110));
        Font name = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 20, new Color(19, 27, 46));
        Font pass = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, new Color(0, 74, 198));
        Font small = FontFactory.getFont(FontFactory.COURIER, 8, new Color(90, 90, 110));
        PdfPTable table = new PdfPTable(2);
        table.setWidthPercentage(100);
        for (Badge b : badges) {
            PdfPCell cell = new PdfPCell();
            cell.setFixedHeight(190f);
            cell.setPadding(12f);
            cell.setBorderColor(new Color(200, 205, 230));
            cell.addElement(new Paragraph(title, event));
            Paragraph n = new Paragraph(b.name(), name);
            n.setSpacingBefore(10f);
            cell.addElement(n);
            cell.addElement(new Paragraph(b.pass().toUpperCase(Locale.ROOT), pass));
            if (b.code() != null && !b.code().isBlank()) {
                try {
                    Image qr = Image.getInstance(UpiQr.png(b.code(), 240));
                    qr.scaleToFit(78f, 78f);
                    qr.setAlignment(Element.ALIGN_RIGHT);
                    cell.addElement(qr);
                } catch (Exception ignored) {
                    // The name still prints; staff can look the pass up by name.
                }
                Paragraph c = new Paragraph(b.code(), small);
                c.setAlignment(Element.ALIGN_RIGHT);
                cell.addElement(c);
            }
            table.addCell(cell);
        }
        if (badges.size() % 2 == 1) {
            PdfPCell blank = new PdfPCell();
            blank.setBorder(Rectangle.NO_BORDER);
            table.addCell(blank);
        }
        doc.add(table);
        doc.close();
        return out.toByteArray();
    }
}
