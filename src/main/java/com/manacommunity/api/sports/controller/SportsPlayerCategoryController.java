package com.manacommunity.api.sports.controller;
import com.manacommunity.api.exception.InvalidInputException;


import com.manacommunity.api.sports.dto.SportsPlayerCategoryRequest;
import com.manacommunity.api.sports.model.SportsPlayerCategory;
import com.manacommunity.api.sports.service.SportsPlayerCategoryService;
import com.manacommunity.api.user.model.AppUser;
import com.manacommunity.api.user.security.UserPrincipal;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.api.service.PermissionCheckService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.util.List;

import static com.manacommunity.api.constants.PermissionConstants.*;
import static com.manacommunity.api.constants.permissions.SportsPermissions.*;
import static com.manacommunity.api.constants.permissions.SportsPermissions.CREATE_EDIT_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.DELETE_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MAIN;
import static com.manacommunity.api.constants.permissions.SportsPermissions.VIEW_SPORTS_MENU;

@Slf4j
@RestController
@RequestMapping("/api/player-categories")
@RequiredArgsConstructor
public class SportsPlayerCategoryController {

    private final SportsPlayerCategoryService categoryService;
    private final LoggedInUserService loggedInUserService;
    private final PermissionCheckService permissionCheckService;

    @GetMapping
    public ResponseEntity<List<SportsPlayerCategory>> getCategories(
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, VIEW_SPORTS_MAIN, VIEW_SPORTS_MENU);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(300, java.util.concurrent.TimeUnit.SECONDS).cachePrivate())
                .body(categoryService.getCategories(loggedInUser));
    }

    @PostMapping
    public ResponseEntity<SportsPlayerCategory> createCategory(
            @Valid @RequestBody SportsPlayerCategoryRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Creating player category name={}", req.getName());

        AppUser loggedInUser = loggedInUserService.resolve(principal);
        String typeValue;
        if (loggedInUser.hasRole(ROLE_SUPER_ADMIN)) {
            typeValue = "DEFAULT";
        } else if (loggedInUser.hasRole(ROLE_VENDOR)) {
            typeValue = "VENDOR";
        } else if (loggedInUser.hasRole(ROLE_ADMIN)) {
            typeValue = "ADMIN";
        } else if (loggedInUser.hasRole(ROLE_SPORTS_ADMIN)) {
            typeValue = "SPORTS_ADMIN";
        } else {
            typeValue = "USER";
        }
        req.setType(typeValue);
        if (!loggedInUser.hasRole(ROLE_SUPER_ADMIN) && req.getCommunityId() == null && loggedInUser.getCommunity() != null) {
            req.setCommunityId(loggedInUser.getCommunity().getId());
        }

        return ResponseEntity.status(HttpStatus.CREATED).body(categoryService.createCategory(req));
    }

    @PutMapping("/{id}")
    public ResponseEntity<SportsPlayerCategory> updateCategory(
            @PathVariable Long id,
            @Valid @RequestBody SportsPlayerCategoryRequest req,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, CREATE_EDIT_SPORTS_MAIN);
        log.info("Updating player category id={}", id);
        AppUser loggedInUser = loggedInUserService.resolve(principal);
        if (!loggedInUser.hasRole(ROLE_SUPER_ADMIN) && req.getCommunityId() == null && loggedInUser.getCommunity() != null) {
            req.setCommunityId(loggedInUser.getCommunity().getId());
        }
        return ResponseEntity.ok(categoryService.updateCategory(id, req));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteCategory(
            @PathVariable Long id,
            @AuthenticationPrincipal UserPrincipal principal) {
        permissionCheckService.requireAnyPermission(principal, DELETE_SPORTS_MAIN);
        log.info("Deleting player category id={}", id);
        categoryService.deleteCategory(id);
        return ResponseEntity.noContent().build();
    }
}
