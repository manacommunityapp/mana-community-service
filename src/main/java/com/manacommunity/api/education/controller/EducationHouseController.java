package com.manacommunity.api.education.controller;

import com.manacommunity.api.education.service.EducationHouseService;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** House system: houses, membership, point categories, the points ledger and the leaderboard. */
@RestController
@RequestMapping("/api/education/institutions/{institutionId}/houses")
@RequiredArgsConstructor
public class EducationHouseController {
    private final EducationHouseService service;

    private static final String ISO = "yyyy-MM-dd";

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.createHouse(a, institutionId, body);
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.houses(a, institutionId);
    }

    @PatchMapping("/{houseId}")
    public Map<String, Object> update(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long houseId, @RequestBody Map<String, Object> body) {
        return service.updateHouse(a, institutionId, houseId, body);
    }

    @PostMapping("/{houseId}/members")
    public Map<String, Object> assign(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long houseId, @RequestBody Map<String, Object> body) {
        return service.assignStudents(a, institutionId, houseId, body);
    }

    @PostMapping("/auto-assign")
    public Map<String, Object> autoAssign(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody(required = false) Map<String, Object> body) {
        return service.autoAssign(a, institutionId, body == null ? Map.of() : body);
    }

    @GetMapping("/members")
    public List<Map<String, Object>> members(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                             @RequestParam(required = false) Long houseId, @RequestParam(required = false) Long academicYearId) {
        return service.members(a, institutionId, houseId, academicYearId);
    }

    @GetMapping("/categories")
    public List<Map<String, Object>> categories(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId) {
        return service.categories(a, institutionId);
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createCategory(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.createCategory(a, institutionId, body);
    }

    @PostMapping("/points")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> award(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @RequestBody Map<String, Object> body) {
        return service.award(a, institutionId, body);
    }

    @PostMapping("/points/{pointId}/reverse")
    public Map<String, Object> reverse(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long pointId, @RequestBody Map<String, Object> body) {
        return service.reverse(a, institutionId, pointId, body);
    }

    @GetMapping("/points")
    public List<Map<String, Object>> ledger(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                            @RequestParam(required = false) Long houseId, @RequestParam(required = false) Long studentId) {
        return service.ledger(a, institutionId, houseId, studentId);
    }

    @GetMapping("/leaderboard")
    public List<Map<String, Object>> leaderboard(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId,
                                                 @RequestParam(required = false) Long academicYearId,
                                                 @RequestParam(required = false) @DateTimeFormat(pattern = ISO) LocalDate from,
                                                 @RequestParam(required = false) @DateTimeFormat(pattern = ISO) LocalDate to) {
        return service.leaderboard(a, institutionId, academicYearId, from, to);
    }

    @GetMapping("/students/{studentId}")
    public Map<String, Object> studentContribution(@AuthenticationPrincipal UserPrincipal a, @PathVariable long institutionId, @PathVariable long studentId) {
        return service.studentContribution(a, institutionId, studentId);
    }
}
