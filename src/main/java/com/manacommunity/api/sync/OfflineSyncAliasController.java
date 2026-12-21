package com.manacommunity.api.sync;

import com.manacommunity.api.sync.dto.SyncDtos.*;
import com.manacommunity.api.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/api/v1/sync")
@RequiredArgsConstructor
public class OfflineSyncAliasController {

    private final OfflineSyncService offlineSyncService;

    @PostMapping("/push")
    public ResponseEntity<PushSyncBatchResult> push(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody PushSyncBatchRequest request) {
        return ResponseEntity.ok(offlineSyncService.processPushSync(SyncCaller.bind(request, principal)));
    }

    @PostMapping("/pull")
    public ResponseEntity<PullSyncResponse> pull(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody PullSyncRequest request) {
        return ResponseEntity.ok(offlineSyncService.processPullSync(SyncCaller.bind(request, principal)));
    }
}
