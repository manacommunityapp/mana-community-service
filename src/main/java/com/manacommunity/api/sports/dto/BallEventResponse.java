package com.manacommunity.api.sports.dto;

public record BallEventResponse(
    Long id,
    Long matchId,
    Integer inningsNumber,
    Integer overNumber,
    Integer ballNumber,
    Integer deliveryNumber,
    Integer runsScored,
    Boolean isBoundary,
    Boolean isSix,
    String extrasType,
    Integer extrasRuns,
    Boolean isWicket,
    String dismissalType,
    Long dismissedPlayerId,
    String dismissedPlayerName,
    Long fielderId,
    String fielderName,
    Long batsmanId,
    String batsmanName,
    Long nonStrikerId,
    String nonStrikerName,
    Long bowlerId,
    String bowlerName,
    Integer totalRuns,
    Integer totalWickets,
    String totalOvers,
    String commentary,
    String timestamp,
    Long matchVersion,
    Long scorerFencingToken
) {
    public BallEventResponse(
        Long id,
        Long matchId,
        Integer inningsNumber,
        Integer overNumber,
        Integer ballNumber,
        Integer deliveryNumber,
        Integer runsScored,
        Boolean isBoundary,
        Boolean isSix,
        String extrasType,
        Integer extrasRuns,
        Boolean isWicket,
        String dismissalType,
        Long dismissedPlayerId,
        String dismissedPlayerName,
        Long fielderId,
        String fielderName,
        Long batsmanId,
        String batsmanName,
        Long nonStrikerId,
        String nonStrikerName,
        Long bowlerId,
        String bowlerName,
        Integer totalRuns,
        Integer totalWickets,
        String totalOvers,
        String commentary,
        String timestamp
    ) {
        this(
            id, matchId, inningsNumber, overNumber, ballNumber, deliveryNumber,
            runsScored, isBoundary, isSix, extrasType, extrasRuns, isWicket,
            dismissalType, dismissedPlayerId, dismissedPlayerName, fielderId, fielderName,
            batsmanId, batsmanName, nonStrikerId, nonStrikerName, bowlerId, bowlerName,
            totalRuns, totalWickets, totalOvers, commentary, timestamp, null, null
        );
    }

    public BallEventResponse withConcurrency(Long matchVersion, Long scorerFencingToken) {
        return new BallEventResponse(
            id, matchId, inningsNumber, overNumber, ballNumber, deliveryNumber,
            runsScored, isBoundary, isSix, extrasType, extrasRuns, isWicket,
            dismissalType, dismissedPlayerId, dismissedPlayerName, fielderId, fielderName,
            batsmanId, batsmanName, nonStrikerId, nonStrikerName, bowlerId, bowlerName,
            totalRuns, totalWickets, totalOvers, commentary, timestamp,
            matchVersion, scorerFencingToken
        );
    }
}
