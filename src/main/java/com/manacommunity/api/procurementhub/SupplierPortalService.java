package com.manacommunity.api.procurementhub;

import com.manacommunity.api.exception.ResourceNotFoundException;
import com.manacommunity.api.model.*;
import com.manacommunity.api.repository.AuctionBidRepository;
import com.manacommunity.api.repository.ProcurementPORepository;
import com.manacommunity.api.repository.ProcurementRFQRepository;
import com.manacommunity.api.repository.SupplierPerformanceEventRepository;
import com.manacommunity.api.repository.SupplierProductRepository;
import com.manacommunity.api.repository.SupplierProfileRepository;
import com.manacommunity.api.repository.SupplierQuoteRepository;
import com.manacommunity.api.user.model.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The supplier's side of the procurement hub, used from Mana Partner. A supplier sees only the
 * requests for quotes open to them, quotes as themselves, and sees and confirms only their own
 * purchase orders. Societies keep running RFQs and awarding quotes from the admin side.
 */
@Service
@RequiredArgsConstructor
public class SupplierPortalService {

    static final List<RFQStatus> QUOTABLE = List.of(RFQStatus.OPEN, RFQStatus.QUOTES_RECEIVED);
    private static final BigDecimal DEFAULT_GST = BigDecimal.valueOf(18);

    private final SupplierProfileRepository supplierRepo;
    private final ProcurementRFQRepository rfqRepo;
    private final SupplierQuoteRepository quoteRepo;
    private final ProcurementPORepository poRepo;
    private final AuctionBidRepository bidRepo;

    @Autowired(required = false)
    private SupplierProductRepository productRepo;

    @Autowired(required = false)
    private SupplierPerformanceEventRepository perfRepo;

    // ── Who the supplier is ──────────────────────────────────────────────

    /**
     * The supplier records this account runs. On first use, unclaimed records whose mobile number
     * matches the account's are linked to it, so a supplier a society added can sign in to Partner.
     */
    @Transactional
    public List<SupplierProfile> myProfiles(AppUser user) {
        List<SupplierProfile> owned = new ArrayList<>(supplierRepo.findByOwnerUserIdAndActiveTrue(user.getId()));
        String digits = lastTenDigits(user.getPhone());
        if (digits != null) {
            for (SupplierProfile s : supplierRepo.findUnclaimedByMobileEnding(digits)) {
                if (!digits.equals(lastTenDigits(s.getMobile()))) continue;
                s.setOwnerUserId(user.getId());
                owned.add(supplierRepo.save(s));
            }
        }
        return owned;
    }

    private List<SupplierProfile> requireProfiles(AppUser user) {
        List<SupplierProfile> mine = myProfiles(user);
        if (mine.isEmpty()) {
            throw new AccessDeniedException("This account is not a registered supplier. Ask the society to add you with this mobile number.");
        }
        return mine;
    }

    static String lastTenDigits(String phone) {
        if (phone == null) return null;
        String d = phone.replaceAll("\\D", "");
        return d.length() >= 10 ? d.substring(d.length() - 10) : null;
    }

    // ── Requests for quotes ──────────────────────────────────────────────

    /** The supplier record that may quote on this RFQ: one that was invited, else one in the RFQ's society. */
    static Optional<SupplierProfile> actingProfile(ProcurementRFQ rfq, List<SupplierProfile> mine) {
        Set<Long> invited = invitedIds(rfq);
        if (!invited.isEmpty()) {
            return mine.stream().filter(s -> invited.contains(s.getId())).findFirst();
        }
        return mine.stream().filter(s -> Objects.equals(s.getCommunityId(), rfq.getCommunityId())).findFirst();
    }

    public static Set<Long> invitedIds(ProcurementRFQ rfq) {
        String raw = rfq.getInvitedSupplierIds();
        if (raw == null || raw.isBlank()) return Set.of();
        return Arrays.stream(raw.split("[,\\s]+"))
                .filter(t -> t.matches("\\d+"))
                .map(Long::valueOf)
                .collect(Collectors.toSet());
    }

    @Transactional
    public List<SupplierRfqView> openRfqs(AppUser user) {
        List<SupplierProfile> mine = requireProfiles(user);
        Set<Long> myIds = ids(mine);
        return rfqRepo.findByStatusInAndQuotationDeadlineGreaterThanEqualOrderByCreatedAtDesc(QUOTABLE, LocalDate.now())
                .stream()
                .filter(rfq -> actingProfile(rfq, mine).isPresent())
                .map(rfq -> SupplierRfqView.of(rfq, myQuote(rfq.getId(), myIds)))
                .toList();
    }

    @Transactional
    public SupplierRfqView rfq(AppUser user, Long rfqId) {
        List<SupplierProfile> mine = requireProfiles(user);
        ProcurementRFQ rfq = visibleRfq(rfqId, mine);
        return SupplierRfqView.of(rfq, myQuote(rfqId, ids(mine)));
    }

    private ProcurementRFQ visibleRfq(Long rfqId, List<SupplierProfile> mine) {
        ProcurementRFQ rfq = rfqRepo.findById(rfqId)
                .orElseThrow(() -> new ResourceNotFoundException("RFQ not found: " + rfqId));
        if (rfq.getStatus() == RFQStatus.DRAFT || actingProfile(rfq, mine).isEmpty()) {
            throw new ResourceNotFoundException("RFQ not found: " + rfqId);
        }
        return rfq;
    }

    private SupplierQuote myQuote(Long rfqId, Set<Long> myIds) {
        return quoteRepo.findByRfqIdAndSupplierIdIn(rfqId, myIds).stream()
                .filter(q -> q.getStatus() != QuoteStatus.WITHDRAWN)
                .findFirst().orElse(null);
    }

    /** Quote as the signed-in supplier. One live quote per RFQ, only while the RFQ is open and before its deadline. */
    @Transactional
    public SupplierQuoteView submitQuote(AppUser user, Long rfqId, QuoteRequest req) {
        List<SupplierProfile> mine = requireProfiles(user);
        ProcurementRFQ rfq = visibleRfq(rfqId, mine);
        SupplierProfile supplier = actingProfile(rfq, mine).orElseThrow();
        if (!QUOTABLE.contains(rfq.getStatus())) {
            throw new IllegalStateException("This request for quotes is no longer taking quotes.");
        }
        if (rfq.getQuotationDeadline() != null && LocalDate.now().isAfter(rfq.getQuotationDeadline())) {
            throw new IllegalStateException("The quotation deadline has passed.");
        }
        if (myQuote(rfqId, ids(mine)) != null) {
            throw new IllegalStateException("You have already quoted on this request. Withdraw it to send a new one.");
        }
        if (req == null || req.items() == null || req.items().isEmpty()) {
            throw new IllegalArgumentException("Add a price for at least one item.");
        }
        LocalDate validUntil = parseDate(req.validUntil(), "valid-until date");
        LocalDate deliveryDate = parseDate(req.deliveryDate(), "delivery date");
        Map<Long, RFQItem> rfqItems = rfq.getItems().stream()
                .collect(Collectors.toMap(RFQItem::getId, i -> i, (a, b) -> a));

        SupplierQuote quote = SupplierQuote.builder()
                .rfq(rfq).supplier(supplier).status(QuoteStatus.SUBMITTED)
                .validUntil(validUntil).deliveryDate(deliveryDate)
                .paymentTerms(req.paymentTerms()).notes(req.notes())
                .build();
        BigDecimal subTotal = BigDecimal.ZERO;
        BigDecimal gst = BigDecimal.ZERO;
        for (QuoteItemRequest line : req.items()) {
            RFQItem asked = line.rfqItemId() == null ? null : rfqItems.get(line.rfqItemId());
            if (asked == null) throw new IllegalArgumentException("Each price must be for an item in this request.");
            if (line.pricePerUnit() == null || line.pricePerUnit().signum() < 0) {
                throw new IllegalArgumentException("Enter a price for " + asked.getProductName() + ".");
            }
            int qty = line.quantity() != null && line.quantity() > 0 ? line.quantity() : asked.getQuantity();
            BigDecimal gstPct = line.gstPercent() != null ? line.gstPercent() : DEFAULT_GST;
            if (gstPct.signum() < 0 || gstPct.compareTo(BigDecimal.valueOf(28)) > 0) {
                throw new IllegalArgumentException("GST must be between 0% and 28%.");
            }
            BigDecimal lineTotal = line.pricePerUnit().multiply(BigDecimal.valueOf(qty));
            subTotal = subTotal.add(lineTotal);
            gst = gst.add(lineTotal.multiply(gstPct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP));
            quote.getItems().add(SupplierQuoteItem.builder()
                    .quote(quote).rfqItemId(asked.getId())
                    .productName(asked.getProductName()).unit(asked.getUnit())
                    .quantity(qty).pricePerUnit(line.pricePerUnit()).gstPercent(gstPct)
                    .totalPrice(lineTotal)
                    .leadTimeDays(line.leadTimeDays() != null ? line.leadTimeDays() : 3)
                    .notes(line.notes())
                    .build());
        }
        BigDecimal delivery = req.deliveryCharge() != null && req.deliveryCharge().signum() > 0 ? req.deliveryCharge() : BigDecimal.ZERO;
        quote.setSubTotal(subTotal);
        quote.setGstAmount(gst);
        quote.setDeliveryCharge(delivery);
        quote.setGrandTotal(subTotal.add(gst).add(delivery));
        SupplierQuote saved = quoteRepo.save(quote);

        rfq.setQuotesReceived((rfq.getQuotesReceived() == null ? 0 : rfq.getQuotesReceived()) + 1);
        if (rfq.getStatus() == RFQStatus.OPEN) rfq.setStatus(RFQStatus.QUOTES_RECEIVED);
        rfqRepo.save(rfq);
        return SupplierQuoteView.of(saved);
    }

    /** Take back a quote the society has not decided on yet. */
    @Transactional
    public SupplierQuoteView withdrawQuote(AppUser user, Long quoteId) {
        Set<Long> myIds = ids(requireProfiles(user));
        SupplierQuote quote = quoteRepo.findById(quoteId)
                .filter(q -> myIds.contains(q.getSupplier().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Quote not found: " + quoteId));
        if (quote.getStatus() != QuoteStatus.SUBMITTED && quote.getStatus() != QuoteStatus.SHORTLISTED) {
            throw new IllegalStateException("Only a quote that has not been decided can be withdrawn.");
        }
        quote.setStatus(QuoteStatus.WITHDRAWN);
        ProcurementRFQ rfq = quote.getRfq();
        if (rfq.getQuotesReceived() != null && rfq.getQuotesReceived() > 0) {
            rfq.setQuotesReceived(rfq.getQuotesReceived() - 1);
            rfqRepo.save(rfq);
        }
        return SupplierQuoteView.of(quoteRepo.save(quote));
    }

    @Transactional
    public List<SupplierQuoteView> myQuotes(AppUser user) {
        return quoteRepo.findBySupplierIdInOrderByCreatedAtDesc(ids(requireProfiles(user)))
                .stream().map(SupplierQuoteView::of).toList();
    }

    // ── Purchase orders ──────────────────────────────────────────────────

    @Transactional
    public List<SupplierPoView> myPurchaseOrders(AppUser user) {
        return poRepo.findBySupplierIdInOrderByCreatedAtDesc(ids(requireProfiles(user)))
                .stream().filter(po -> po.getStatus() != POStatus.DRAFT)
                .map(SupplierPoView::of).toList();
    }

    /** The supplier confirms a purchase order the society sent them. */
    @Transactional
    public SupplierPoView acknowledge(AppUser user, Long poId) {
        Set<Long> myIds = ids(requireProfiles(user));
        ProcurementPO po = poRepo.findById(poId)
                .filter(p -> myIds.contains(p.getSupplier().getId()) && p.getStatus() != POStatus.DRAFT)
                .orElseThrow(() -> new ResourceNotFoundException("Purchase order not found: " + poId));
        if (po.getStatus() == POStatus.ACKNOWLEDGED) return SupplierPoView.of(po);
        if (po.getStatus() != POStatus.SENT) {
            throw new IllegalStateException("Only a purchase order that has been sent can be confirmed.");
        }
        po.setStatus(POStatus.ACKNOWLEDGED);
        po.setUpdatedAt(LocalDateTime.now());
        return SupplierPoView.of(poRepo.save(po));
    }

    // ── Reverse auctions ─────────────────────────────────────────────────
    // Supplier bids record the supplier record's id in AuctionBid.supplierId.

    static boolean auctionOpen(ProcurementRFQ rfq) {
        return Boolean.TRUE.equals(rfq.getIsReverseAuction()) && QUOTABLE.contains(rfq.getStatus())
                && (rfq.getAuctionDeadline() == null || LocalDateTime.now().isBefore(rfq.getAuctionDeadline()));
    }

    /** Live auctions open to this supplier, with the lowest bid so far and the supplier's own bid and rank. */
    @Transactional
    public List<SupplierAuctionView> openAuctions(AppUser user) {
        List<SupplierProfile> mine = requireProfiles(user);
        return rfqRepo.findByIsReverseAuctionTrueAndStatusInOrderByCreatedAtDesc(QUOTABLE)
                .stream()
                .filter(SupplierPortalService::auctionOpen)
                .filter(rfq -> actingProfile(rfq, mine).isPresent())
                .map(rfq -> auctionView(rfq, actingProfile(rfq, mine).get()))
                .toList();
    }

    /** Place or lower a bid. A new bid replaces the supplier's earlier one; it must stay at or under the reserve price. */
    @Transactional
    public SupplierAuctionView placeBid(AppUser user, Long rfqId, BidRequest req) {
        List<SupplierProfile> mine = requireProfiles(user);
        ProcurementRFQ rfq = visibleRfq(rfqId, mine);
        if (!Boolean.TRUE.equals(rfq.getIsReverseAuction())) throw new ResourceNotFoundException("Auction not found: " + rfqId);
        if (!auctionOpen(rfq)) throw new IllegalStateException("This auction has closed.");
        if (req == null || req.bidAmount() == null || req.bidAmount().signum() <= 0) {
            throw new IllegalArgumentException("Enter a bid amount above zero.");
        }
        if (rfq.getReservePrice() != null && req.bidAmount().compareTo(rfq.getReservePrice()) > 0) {
            throw new IllegalArgumentException("Your bid is above the society's maximum price for this auction.");
        }
        SupplierProfile supplier = actingProfile(rfq, mine).orElseThrow();
        bidRepo.findByRfqIdAndSupplierId(rfqId, supplier.getId()).stream()
                .filter(b -> b.getStatus() == AuctionBidStatus.ACTIVE)
                .forEach(b -> { b.setStatus(AuctionBidStatus.WITHDRAWN); bidRepo.save(b); });
        bidRepo.save(AuctionBid.builder()
                .rfqId(rfqId).supplierId(supplier.getId()).supplierName(supplier.getBusinessName())
                .bidAmount(req.bidAmount())
                .deliveryDays(req.deliveryDays() != null && req.deliveryDays() > 0 ? req.deliveryDays() : null)
                .notes(req.notes()).status(AuctionBidStatus.ACTIVE).communityId(rfq.getCommunityId())
                .build());
        return auctionView(rfq, supplier);
    }

    @Transactional
    public SupplierAuctionView withdrawBid(AppUser user, Long rfqId) {
        List<SupplierProfile> mine = requireProfiles(user);
        ProcurementRFQ rfq = visibleRfq(rfqId, mine);
        if (!auctionOpen(rfq)) throw new IllegalStateException("This auction has closed.");
        SupplierProfile supplier = actingProfile(rfq, mine).orElseThrow();
        bidRepo.findByRfqIdAndSupplierId(rfqId, supplier.getId()).stream()
                .filter(b -> b.getStatus() == AuctionBidStatus.ACTIVE)
                .forEach(b -> { b.setStatus(AuctionBidStatus.WITHDRAWN); bidRepo.save(b); });
        return auctionView(rfq, supplier);
    }

    private SupplierAuctionView auctionView(ProcurementRFQ rfq, SupplierProfile supplier) {
        List<AuctionBid> live = bidRepo.findByRfqIdAndStatusOrderByBidAmountAsc(rfq.getId(), AuctionBidStatus.ACTIVE);
        BigDecimal myBid = null;
        Integer myRank = null;
        for (int i = 0; i < live.size(); i++) {
            if (Objects.equals(live.get(i).getSupplierId(), supplier.getId())) {
                myBid = live.get(i).getBidAmount();
                myRank = i + 1;
                break;
            }
        }
        boolean won = bidRepo.findByRfqIdAndSupplierId(rfq.getId(), supplier.getId()).stream()
                .anyMatch(b -> b.getStatus() == AuctionBidStatus.AWARDED);
        return new SupplierAuctionView(SupplierRfqView.of(rfq, null), rfq.getAuctionDeadline(),
                live.size(), live.isEmpty() ? null : live.get(0).getBidAmount(), myBid, myRank, won);
    }

    public record BidRequest(BigDecimal bidAmount, Integer deliveryDays, String notes) {}

    /** Other suppliers stay anonymous and the society's maximum price stays hidden: only the lowest bid and the number of bids are shown. */
    public record SupplierAuctionView(SupplierRfqView rfq, LocalDateTime auctionDeadline,
                                      int bidCount, BigDecimal lowestBid, BigDecimal myBid, Integer myRank, boolean won) {}

    // ── Helpers and shapes ───────────────────────────────────────────────

    private static Set<Long> ids(List<SupplierProfile> profiles) {
        return profiles.stream().map(SupplierProfile::getId).collect(Collectors.toSet());
    }

    private static LocalDate parseDate(String raw, String label) {
        try {
            return LocalDate.parse(raw);
        } catch (Exception e) {
            throw new IllegalArgumentException("Enter a valid " + label + " (YYYY-MM-DD).");
        }
    }

    public record QuoteRequest(List<QuoteItemRequest> items, BigDecimal deliveryCharge,
                               String validUntil, String deliveryDate, String paymentTerms, String notes) {}

    public record QuoteItemRequest(Long rfqItemId, Integer quantity, BigDecimal pricePerUnit,
                                   BigDecimal gstPercent, Integer leadTimeDays, String notes) {}

    /** What a supplier sees of an RFQ: the items and dates, never the society's budget or other suppliers. */
    public record SupplierRfqView(Long id, String rfqNumber, String title, String description, String status,
                                  List<Item> items, String deliveryLocation, LocalDate deliveryDeadline,
                                  LocalDate quotationDeadline, SupplierQuoteView myQuote) {
        public record Item(Long id, String productName, String description, String category,
                           String unit, Integer quantity, String specifications) {}

        static SupplierRfqView of(ProcurementRFQ r, SupplierQuote mine) {
            return new SupplierRfqView(r.getId(), r.getRfqNumber(), r.getTitle(), r.getDescription(),
                    r.getStatus().name(),
                    r.getItems().stream().map(i -> new Item(i.getId(), i.getProductName(), i.getDescription(),
                            i.getCategory() != null ? i.getCategory().name() : null, i.getUnit(), i.getQuantity(),
                            i.getSpecifications())).toList(),
                    r.getDeliveryLocation(), r.getDeliveryDeadline(), r.getQuotationDeadline(),
                    mine != null ? SupplierQuoteView.of(mine) : null);
        }
    }

    public record SupplierQuoteView(Long id, Long rfqId, String rfqNumber, String rfqTitle, String status,
                                    BigDecimal subTotal, BigDecimal gstAmount, BigDecimal deliveryCharge,
                                    BigDecimal grandTotal, LocalDate validUntil, LocalDate deliveryDate,
                                    String paymentTerms, String notes, LocalDateTime createdAt) {
        static SupplierQuoteView of(SupplierQuote q) {
            ProcurementRFQ r = q.getRfq();
            return new SupplierQuoteView(q.getId(), r.getId(), r.getRfqNumber(), r.getTitle(), q.getStatus().name(),
                    q.getSubTotal(), q.getGstAmount(), q.getDeliveryCharge(), q.getGrandTotal(),
                    q.getValidUntil(), q.getDeliveryDate(), q.getPaymentTerms(), q.getNotes(), q.getCreatedAt());
        }
    }

    public record SupplierPoView(Long id, String poNumber, String rfqNumber, String status,
                                 List<Line> items, BigDecimal subTotal, BigDecimal gstAmount,
                                 BigDecimal deliveryCharge, BigDecimal grandTotal, LocalDate deliveryDeadline,
                                 String deliveryAddress, String paymentTerms, String notes, LocalDateTime createdAt) {
        public record Line(String productName, String unit, Integer quantity, BigDecimal pricePerUnit,
                           BigDecimal gstPercent, BigDecimal totalPrice) {}

        static SupplierPoView of(ProcurementPO po) {
            return new SupplierPoView(po.getId(), po.getPoNumber(), po.getRfqNumber(), po.getStatus().name(),
                    po.getItems().stream().map(i -> new Line(i.getProductName(), i.getUnit(), i.getQuantity(),
                            i.getPricePerUnit(), i.getGstPercent(), i.getTotalPrice())).toList(),
                    po.getSubTotal(), po.getGstAmount(), po.getDeliveryCharge(), po.getGrandTotal(),
                    po.getDeliveryDeadline(), po.getDeliveryAddress(), po.getPaymentTerms(), po.getNotes(),
                    po.getCreatedAt());
        }
    }

    // ── Supplier catalogue & reliability feedback ────────────────────────

    @Transactional
    public List<SupplierProductView> myProducts(AppUser user) {
        List<SupplierProfile> mine = requireProfiles(user);
        List<SupplierProductView> out = new ArrayList<>();
        for (SupplierProfile s : mine) {
            productRepo.findBySupplierIdAndActiveTrue(s.getId())
                    .forEach(p -> out.add(SupplierProductView.of(p)));
        }
        return out;
    }

    @Transactional
    public SupplierProductView createProduct(AppUser user, SupplierProductInput req) {
        List<SupplierProfile> mine = requireProfiles(user);
        SupplierProfile supplier = req.supplierId() != null
                ? mine.stream().filter(s -> Objects.equals(s.getId(), req.supplierId())).findFirst()
                        .orElseThrow(() -> new AccessDeniedException("Supplier profile not owned by this account."))
                : mine.get(0);
        if (req.name() == null || req.name().isBlank() || req.wholesalePrice() == null || req.wholesalePrice().signum() < 0) {
            throw new IllegalArgumentException("Product name and non-negative wholesale price are required.");
        }
        ProcurementCategory cat = ProcurementCategory.OTHER;
        if (req.category() != null) {
            try { cat = ProcurementCategory.valueOf(req.category()); } catch (IllegalArgumentException ignored) {}
        }
        SupplierProduct saved = productRepo.save(SupplierProduct.builder()
                .supplier(supplier)
                .name(req.name().trim())
                .description(req.description())
                .category(cat)
                .unit(req.unit() != null && !req.unit().isBlank() ? req.unit().trim() : "units")
                .wholesalePrice(req.wholesalePrice())
                .retailPrice(req.retailPrice())
                .moq(req.moq() != null && req.moq() > 0 ? req.moq() : 1)
                .gstPercent(req.gstPercent() != null ? req.gstPercent() : DEFAULT_GST)
                .leadTimeDays(req.leadTimeDays() != null && req.leadTimeDays() >= 0 ? req.leadTimeDays() : 3)
                .inStock(req.inStock() == null || req.inStock())
                .active(true)
                .build());
        return SupplierProductView.of(saved);
    }

    @Transactional
    public SupplierProductView updateProduct(AppUser user, Long productId, SupplierProductInput req) {
        Set<Long> myIds = ids(requireProfiles(user));
        SupplierProduct product = productRepo.findById(productId)
                .filter(p -> myIds.contains(p.getSupplier().getId()))
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productId));
        if (req.name() != null && !req.name().isBlank()) product.setName(req.name().trim());
        if (req.description() != null) product.setDescription(req.description());
        if (req.category() != null) {
            try { product.setCategory(ProcurementCategory.valueOf(req.category())); } catch (IllegalArgumentException ignored) {}
        }
        if (req.unit() != null && !req.unit().isBlank()) product.setUnit(req.unit().trim());
        if (req.wholesalePrice() != null) product.setWholesalePrice(req.wholesalePrice());
        if (req.retailPrice() != null) product.setRetailPrice(req.retailPrice());
        if (req.moq() != null && req.moq() > 0) product.setMoq(req.moq());
        if (req.gstPercent() != null) product.setGstPercent(req.gstPercent());
        if (req.leadTimeDays() != null && req.leadTimeDays() >= 0) product.setLeadTimeDays(req.leadTimeDays());
        if (req.inStock() != null) product.setInStock(req.inStock());
        return SupplierProductView.of(productRepo.save(product));
    }

    @Transactional
    public List<SupplierFeedbackView> myPerformanceEvents(AppUser user) {
        List<Long> myIds = new ArrayList<>(ids(requireProfiles(user)));
        if (myIds.isEmpty()) return List.of();
        return perfRepo.findBySupplierIdInOrderByCreatedAtDesc(myIds)
                .stream().map(SupplierFeedbackView::of).toList();
    }

    @Transactional
    public SupplierFeedbackView respondToPerformanceEvent(AppUser user, Long eventId, String response) {
        Set<Long> myIds = ids(requireProfiles(user));
        if (response == null || response.isBlank()) {
            throw new IllegalArgumentException("Enter a response message.");
        }
        SupplierPerformanceEvent ev = perfRepo.findById(eventId)
                .filter(e -> myIds.contains(e.getSupplierId()))
                .orElseThrow(() -> new ResourceNotFoundException("Performance record not found: " + eventId));
        ev.setSupplierResponse(response.trim());
        ev.setSupplierRespondedAt(LocalDateTime.now());
        return SupplierFeedbackView.of(perfRepo.save(ev));
    }

    public record SupplierProductInput(
            Long supplierId, String name, String description, String category, String unit,
            BigDecimal wholesalePrice, BigDecimal retailPrice, Integer moq,
            BigDecimal gstPercent, Integer leadTimeDays, Boolean inStock
    ) {}

    public record SupplierProductView(
            Long id, Long supplierId, String supplierName, String name, String description,
            String category, String unit, BigDecimal wholesalePrice, BigDecimal retailPrice,
            Integer moq, BigDecimal gstPercent, Integer leadTimeDays, Boolean inStock,
            LocalDateTime createdAt
    ) {
        static SupplierProductView of(SupplierProduct p) {
            return new SupplierProductView(p.getId(), p.getSupplier().getId(), p.getSupplier().getBusinessName(),
                    p.getName(), p.getDescription(), p.getCategory().name(), p.getUnit(),
                    p.getWholesalePrice(), p.getRetailPrice(), p.getMoq(), p.getGstPercent(),
                    p.getLeadTimeDays(), p.getInStock(), p.getCreatedAt());
        }
    }

    public record SupplierFeedbackView(
            Long id, Long supplierId, Long poId, Long rfqId, Long communityId,
            String eventType, BigDecimal numericValue, Boolean onTimeFlag,
            String notes, String supplierResponse, LocalDateTime supplierRespondedAt,
            LocalDateTime createdAt
    ) {
        static SupplierFeedbackView of(SupplierPerformanceEvent e) {
            return new SupplierFeedbackView(e.getId(), e.getSupplierId(), e.getPoId(), e.getRfqId(),
                    e.getCommunityId(), e.getEventType().name(), e.getNumericValue(), e.getOnTimeFlag(),
                    e.getNotes(), e.getSupplierResponse(), e.getSupplierRespondedAt(), e.getCreatedAt());
        }
    }
}
