package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationEcosystemService;
import com.manacommunity.api.education.service.EducationFinanceService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController @RequestMapping("/api/education") @RequiredArgsConstructor
public class EducationEcosystemController {
    private final EducationEcosystemService service;
    private final EducationFinanceService financeService;
    @PostMapping("/sports/leagues") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> league(@AuthenticationPrincipal UserPrincipal a,@RequestBody Map<String,Object>b){return service.createLeague(a,b);}
    @GetMapping("/sports/leagues") public List<Map<String,Object>> leagues(@AuthenticationPrincipal UserPrincipal a,@RequestParam(required=false)String division){return service.leagues(a,division);}
    @PostMapping("/sports/leagues/{leagueId}/institutions/{institutionId}") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> invite(@AuthenticationPrincipal UserPrincipal a,@PathVariable long leagueId,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.inviteInstitution(a,leagueId,institutionId,b);}
    @PostMapping("/sports/participants/{participantId}/status") public Map<String,Object> respond(@AuthenticationPrincipal UserPrincipal a,@PathVariable long participantId,@RequestBody Map<String,Object>b){return service.respondLeague(a,participantId,String.valueOf(b.get("status")));}
    @GetMapping("/sports/leagues/{leagueId}/participants") public List<Map<String,Object>> participants(@AuthenticationPrincipal UserPrincipal a,@PathVariable long leagueId){return service.participants(a,leagueId);}
    @PostMapping("/sports/leagues/{leagueId}/matches") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> match(@AuthenticationPrincipal UserPrincipal a,@PathVariable long leagueId,@RequestBody Map<String,Object>b){return service.createMatch(a,leagueId,b);}
    @GetMapping("/sports/leagues/{leagueId}/matches") public List<Map<String,Object>> matches(@AuthenticationPrincipal UserPrincipal a,@PathVariable long leagueId){return service.matches(a,leagueId);}
    @GetMapping("/sports/leagues/{leagueId}/standings") public List<Map<String,Object>> standings(@AuthenticationPrincipal UserPrincipal a,@PathVariable long leagueId){return service.standings(a,leagueId);}
    @PostMapping("/sports/matches/{matchId}/score") public Map<String,Object> score(@AuthenticationPrincipal UserPrincipal a,@PathVariable long matchId,@RequestBody Map<String,Object>b){return service.scoreMatch(a,matchId,b);}

    @PostMapping("/institutions/{institutionId}/marketplace/listings") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> listing(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createListing(a,institutionId,b);}
    @GetMapping("/marketplace/listings") public List<Map<String,Object>> listings(@AuthenticationPrincipal UserPrincipal a,@RequestParam(required=false)String category){return service.listings(a,category);}
    @PostMapping("/marketplace/listings/{listingId}/orders") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> order(@AuthenticationPrincipal UserPrincipal a,@PathVariable long listingId,@RequestBody Map<String,Object>b){return service.orderListing(a,listingId,Integer.parseInt(String.valueOf(b.getOrDefault("quantity",1))));}
    @PatchMapping("/marketplace/orders/{orderId}") public Map<String,Object> orderStatus(@AuthenticationPrincipal UserPrincipal a,@PathVariable long orderId,@RequestBody Map<String,Object>b){return service.updateOrder(a,orderId,String.valueOf(b.get("status")),b.get("paymentReference")==null?null:b.get("paymentReference").toString());}

    @PostMapping("/institutions/{institutionId}/network/posts") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> createNetworkPost(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createNetworkPost(a,institutionId,b);}
    @GetMapping("/network/posts") public List<Map<String,Object>> networkPosts(@AuthenticationPrincipal UserPrincipal a,@RequestParam(required=false)String postType){return service.networkPosts(a,postType);}
    @PostMapping("/network/posts/{postId}/comments") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> addNetworkComment(@AuthenticationPrincipal UserPrincipal a,@PathVariable long postId,@RequestBody Map<String,Object>b){return service.addNetworkComment(a,postId,b);}
    @GetMapping("/network/posts/{postId}/comments") public List<Map<String,Object>> networkComments(@AuthenticationPrincipal UserPrincipal a,@PathVariable long postId){return service.networkComments(a,postId);}

    @GetMapping("/scholarships/programs") public List<Map<String,Object>> networkScholarships(@AuthenticationPrincipal UserPrincipal a){return financeService.networkScholarshipPrograms(a);}
    @PostMapping("/scholarships/programs/{programId}/students/{studentId}/apply") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> applyScholarship(@AuthenticationPrincipal UserPrincipal a,@PathVariable long programId,@PathVariable long studentId,@RequestBody Map<String,Object>b){return financeService.applyScholarship(a,programId,studentId,b);}

    @PostMapping("/institutions/{institutionId}/tutors") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> createTutor(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createTutor(a,institutionId,b);}
    @GetMapping("/tutors") public List<Map<String,Object>> tutors(@AuthenticationPrincipal UserPrincipal a,@RequestParam(required=false)String subject){return service.tutors(a,subject);}
    @PostMapping("/marketplace/listings/{listingId}/reviews") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> reviewListing(@AuthenticationPrincipal UserPrincipal a,@PathVariable long listingId,@RequestBody Map<String,Object>b){return service.reviewListing(a,listingId,b);}
    @GetMapping("/marketplace/listings/{listingId}/reviews") public List<Map<String,Object>> listingReviews(@AuthenticationPrincipal UserPrincipal a,@PathVariable long listingId){return service.listingReviews(a,listingId);}

    @PostMapping("/institutions/{institutionId}/sports/tournaments") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> linkOrCreateSportsTournament(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.linkOrCreateSportsTournament(a,institutionId,b);}
    @GetMapping("/institutions/{institutionId}/sports/tournaments")
    public List<Map<String,Object>> bridgedSportsTournaments(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestParam(required=false) String division){return service.bridgedSportsTournaments(a,institutionId,division);}
    @DeleteMapping("/institutions/{institutionId}/sports/tournaments/{linkId}")
    public Map<String,Object> unlinkSportsTournament(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long linkId){return service.unlinkSportsTournament(a,institutionId,linkId);}

    @PostMapping("/institutions/{institutionId}/events") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> linkOrCreateCommunityEvent(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.linkOrCreateCommunityEvent(a,institutionId,b);}
    @GetMapping("/institutions/{institutionId}/events")
    public List<Map<String,Object>> bridgedCommunityEvents(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestParam(required=false) String category){return service.bridgedCommunityEvents(a,institutionId,category);}
    @DeleteMapping("/institutions/{institutionId}/events/{linkId}")
    public Map<String,Object> unlinkCommunityEvent(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long linkId){return service.unlinkCommunityEvent(a,institutionId,linkId);}

    @PostMapping("/institutions/{institutionId}/events/{eventId}/ticket-categories") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addEventTicketCategory(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long eventId,@RequestBody Map<String,Object>b){return service.addEventTicketCategory(a,institutionId,eventId,b);}
    @GetMapping("/institutions/{institutionId}/events/{eventId}/ticket-categories")
    public List<Map<String,Object>> eventTicketCategories(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long eventId){return service.eventTicketCategories(a,institutionId,eventId);}
    @PostMapping("/institutions/{institutionId}/events/{eventId}/gallery") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> addEventGalleryItem(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long eventId,@RequestBody Map<String,Object>b){return service.addEventGalleryItem(a,institutionId,eventId,b);}
    @GetMapping("/institutions/{institutionId}/events/{eventId}/gallery")
    public List<Map<String,Object>> eventGallery(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long eventId){return service.eventGallery(a,institutionId,eventId);}

    @PatchMapping("/institutions/{institutionId}/marketplace/listings/{listingId}/commerce-link")
    public Map<String,Object> linkListingCommerce(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long listingId,@RequestBody Map<String,Object>b){return service.linkListingToCommerce(a,institutionId,listingId,b);}

    @PostMapping("/moderation/reports") @ResponseStatus(HttpStatus.CREATED)
    public Map<String,Object> createModerationReport(@AuthenticationPrincipal UserPrincipal a,@RequestBody Map<String,Object>b){return service.createModerationReport(a,b);}
    @GetMapping("/institutions/{institutionId}/moderation/reports")
    public List<Map<String,Object>> moderationReports(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestParam(required=false) String status){return service.moderationReports(a,institutionId,status);}
    @PostMapping("/institutions/{institutionId}/moderation/reports/{reportId}/review")
    public Map<String,Object> reviewModerationReport(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@PathVariable long reportId,@RequestBody Map<String,Object>b){return service.reviewModerationReport(a,institutionId,reportId,b);}
}
