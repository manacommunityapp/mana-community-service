package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationEcosystemService;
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
    @PostMapping("/sports/leagues") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> league(@AuthenticationPrincipal UserPrincipal a,@RequestBody Map<String,Object>b){return service.createLeague(a,b);}
    @GetMapping("/sports/leagues") public List<Map<String,Object>> leagues(@AuthenticationPrincipal UserPrincipal a){return service.leagues(a);}
    @PostMapping("/sports/leagues/{leagueId}/institutions/{institutionId}") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> invite(@AuthenticationPrincipal UserPrincipal a,@PathVariable long leagueId,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.inviteInstitution(a,leagueId,institutionId,b);}
    @PostMapping("/sports/participants/{participantId}/status") public Map<String,Object> respond(@AuthenticationPrincipal UserPrincipal a,@PathVariable long participantId,@RequestBody Map<String,Object>b){return service.respondLeague(a,participantId,String.valueOf(b.get("status")));}
    @PostMapping("/sports/leagues/{leagueId}/matches") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> match(@AuthenticationPrincipal UserPrincipal a,@PathVariable long leagueId,@RequestBody Map<String,Object>b){return service.createMatch(a,leagueId,b);}
    @GetMapping("/sports/leagues/{leagueId}/matches") public List<Map<String,Object>> matches(@AuthenticationPrincipal UserPrincipal a,@PathVariable long leagueId){return service.matches(a,leagueId);}
    @PostMapping("/sports/matches/{matchId}/score") public Map<String,Object> score(@AuthenticationPrincipal UserPrincipal a,@PathVariable long matchId,@RequestBody Map<String,Object>b){return service.scoreMatch(a,matchId,b);}

    @PostMapping("/institutions/{institutionId}/marketplace/listings") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> listing(@AuthenticationPrincipal UserPrincipal a,@PathVariable long institutionId,@RequestBody Map<String,Object>b){return service.createListing(a,institutionId,b);}
    @GetMapping("/marketplace/listings") public List<Map<String,Object>> listings(@AuthenticationPrincipal UserPrincipal a,@RequestParam(required=false)String category){return service.listings(a,category);}
    @PostMapping("/marketplace/listings/{listingId}/orders") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> order(@AuthenticationPrincipal UserPrincipal a,@PathVariable long listingId,@RequestBody Map<String,Object>b){return service.orderListing(a,listingId,Integer.parseInt(String.valueOf(b.getOrDefault("quantity",1))));}
    @PatchMapping("/marketplace/orders/{orderId}") public Map<String,Object> orderStatus(@AuthenticationPrincipal UserPrincipal a,@PathVariable long orderId,@RequestBody Map<String,Object>b){return service.updateOrder(a,orderId,String.valueOf(b.get("status")),b.get("paymentReference")==null?null:b.get("paymentReference").toString());}
}
