package com.manacommunity.api.survey;

import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/surveys")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class SurveyController {

    private final SurveyService service;
    private final LoggedInUserService loggedInUserService;

    public record Submission(Map<Long, List<String>> responses) {
    }

    @GetMapping
    public List<SurveyService.SurveyView> list(@AuthenticationPrincipal UserPrincipal principal) {
        return service.list(loggedInUserService.resolve(principal), LocalDate.now());
    }

    @GetMapping("/{id}")
    public SurveyService.SurveyView get(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.get(loggedInUserService.resolve(principal), id, LocalDate.now());
    }

    @PostMapping
    public ResponseEntity<SurveyService.SurveyView> create(@RequestBody SurveyService.Input input,
                                                           @AuthenticationPrincipal UserPrincipal principal) {
        AppUser office = loggedInUserService.resolve(principal);
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(office, input, LocalDate.now()));
    }

    @PostMapping("/{id}/responses")
    public ResponseEntity<Void> submit(@PathVariable Long id, @RequestBody Submission submission,
                                       @AuthenticationPrincipal UserPrincipal principal) {
        service.submit(loggedInUserService.resolve(principal), id, submission.responses(), LocalDate.now());
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @PutMapping("/{id}/close")
    public Survey close(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.close(loggedInUserService.resolve(principal), id);
    }

    @GetMapping("/{id}/results")
    public SurveyService.Results results(@PathVariable Long id, @AuthenticationPrincipal UserPrincipal principal) {
        return service.results(loggedInUserService.resolve(principal), id);
    }
}
