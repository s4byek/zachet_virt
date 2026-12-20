package edu.rutmiit.reservation.service.service;

import edu.rutmiit.reservation.apicontract.dto.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;

@Component
public class ReservationSnapshot {
    private final JsonMapper json;

    public ReservationSnapshot(JsonMapper json) {
        this.json = json;
    }

    public String write(ReservationResponse response) {
        return json.writeValueAsString(response);
    }

    public ReservationResponse read(String body) {
        var node = json.readTree(body);
        var table = node.path("table");
        var deposit = node.path("depositBreakdown");
        return ReservationResponse.builder()
                .id(node.path("id").asLong())
                .table(RestaurantTableResponse.builder().id(table.path("id").asLong())
                        .number(text(table, "number")).hallType(HallType.valueOf(text(table, "hallType")))
                        .capacity(table.path("capacity").asInt()).nearWindow(table.path("nearWindow").asBoolean())
                        .active(table.path("active").asBoolean()).build())
                .guestName(text(node, "guestName")).phone(text(node, "phone")).email(text(node, "email"))
                .guestsCount(node.path("guestsCount").asInt())
                .startTime(time(node, "startTime")).endTime(time(node, "endTime"))
                .status(ReservationStatus.valueOf(text(node, "status")))
                .depositAmount(node.path("depositAmount").asInt())
                .depositBreakdown(deposit.isMissingNode() || deposit.isNull() ? null : DepositBreakdownResponse.builder()
                        .baseDeposit(deposit.path("baseDeposit").asInt())
                        .dayMultiplier(deposit.path("dayMultiplier").asDouble())
                        .occupancyMultiplier(deposit.path("occupancyMultiplier").asDouble())
                        .durationMultiplier(deposit.path("durationMultiplier").asDouble())
                        .placementMultiplier(deposit.path("placementMultiplier").asDouble())
                        .guestMultiplier(deposit.path("guestMultiplier").asDouble())
                        .finalMultiplier(deposit.path("finalMultiplier").asDouble())
                        .occupiedTables(deposit.path("occupiedTables").asInt())
                        .totalTables(deposit.path("totalTables").asInt())
                        .occupancyPercent(deposit.path("occupancyPercent").asDouble())
                        .rawAmount(deposit.path("rawAmount").asInt())
                        .roundedAmount(deposit.path("roundedAmount").asInt()).build())
                .createdAt(time(node, "createdAt")).updatedAt(time(node, "updatedAt")).build();
    }

    private static String text(JsonNode node, String name) {
        JsonNode value = node.get(name);
        return value == null || value.isNull() ? null : value.asString();
    }

    private static LocalDateTime time(JsonNode node, String name) {
        String value = text(node, name);
        return value == null ? null : LocalDateTime.parse(value);
    }
}
