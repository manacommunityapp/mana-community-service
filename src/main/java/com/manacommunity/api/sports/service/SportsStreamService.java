package com.manacommunity.api.sports.service;

import com.manacommunity.api.sports.dto.LiveStreamSummary;
import com.manacommunity.api.sports.dto.SportsStreamCameraRequest;
import com.manacommunity.api.sports.dto.SportsStreamResponse;
import com.manacommunity.api.sports.dto.StreamTarget;
import com.manacommunity.api.user.model.AppUser;

import java.util.List;

public interface SportsStreamService {
    SportsStreamResponse getStream(StreamTarget target, AppUser viewer);
    SportsStreamResponse startStream(StreamTarget target, String title, AppUser manager);
    SportsStreamResponse endStream(StreamTarget target, AppUser manager);
    SportsStreamResponse addCamera(StreamTarget target, SportsStreamCameraRequest request, AppUser manager);
    SportsStreamResponse removeCamera(StreamTarget target, Long cameraId, AppUser manager);
    SportsStreamResponse switchActiveCamera(StreamTarget target, Long cameraId, AppUser manager);
    SportsStreamResponse postMessage(StreamTarget target, String text, AppUser author);
    SportsStreamResponse postCommentary(StreamTarget target, String text, AppUser manager);
    List<LiveStreamSummary> liveStreams(StreamTarget.Kind kind, AppUser viewer);
}
