package edu.rutmiit.reservation.apicontract.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Итоговый депозит; расшифровка доступна только оператору")
public class DepositBreakdownResponse {
    @Schema(description = "Базовый депозит до применения коэффициентов; только для оператора")
    private final Integer baseDeposit;

    @Schema(description = "Коэффициент выходного дня; только для оператора")
    private final Double dayMultiplier;

    @Schema(description = "Коэффициент загрузки ресторана; только для оператора")
    private final Double occupancyMultiplier;

    @Schema(description = "Коэффициент длительности бронирования; только для оператора")
    private final Double durationMultiplier;

    @Schema(description = "Коэффициент размещения; только для оператора")
    private final Double placementMultiplier;

    @Schema(description = "Коэффициент количества гостей; только для оператора")
    private final Double guestMultiplier;

    @Schema(description = "Итоговый общий множитель; только для оператора")
    private final Double finalMultiplier;

    @Schema(description = "Количество занятых столов; только для оператора")
    private final Integer occupiedTables;

    @Schema(description = "Количество активных столов; только для оператора")
    private final Integer totalTables;

    @Schema(description = "Процент занятости столов; только для оператора")
    private final Double occupancyPercent;

    @Schema(description = "Сумма до округления; только для оператора")
    private final Integer rawAmount;

    @Schema(description = "Итоговая сумма депозита", example = "2300")
    private final Integer roundedAmount;

    @Schema(description = "Объяснение расчёта на русском языке; только для оператора")
    public String getExplanation() {
        if (baseDeposit == null) return null;
        var number = new DecimalFormat("0.####", DecimalFormatSymbols.getInstance(Locale.forLanguageTag("ru-RU")));
        return "Базовый депозит: " + baseDeposit + " ₽. Занято столиков: " + occupiedTables + " из "
                + totalTables + " (" + number.format(occupancyPercent) + "%)."
                + "\nКоэффициенты: день недели — " + number.format(dayMultiplier)
                + "; загрузка — " + number.format(occupancyMultiplier)
                + "; длительность — " + number.format(durationMultiplier)
                + "; размещение — " + number.format(placementMultiplier)
                + "; количество гостей — " + number.format(guestMultiplier)
                + ". Общий коэффициент: " + number.format(finalMultiplier) + "."
                + "\nСумма до округления: " + rawAmount + " ₽. Итог: " + roundedAmount
                + " ₽ (округление вверх до сотен).";
    }
}
