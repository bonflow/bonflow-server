package ch.bonflow.ordering;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * Payments of a period: totals per payment method and the single payments. {@code amount} is what
 * was paid with the submission, {@code cancelled} the value of items of that submission cancelled
 * afterwards; the totals are net (paid minus cancelled).
 */
public record PaymentReport(List<MethodTotal> methods, int count, BigDecimal total, BigDecimal cancelledTotal,
        List<Line> lines) {

    /** {@code amount} is net of cancellations. */
    public record MethodTotal(String methodName, int count, BigDecimal amount, BigDecimal cancelled) {
    }

    /** {@code tendered} and {@code change} are only set for cash. */
    public record Line(Instant paidAt, UUID orderId, String tableLabel, String waiterName, String methodName,
            BigDecimal amount, BigDecimal cancelled, BigDecimal tendered, BigDecimal change) {

        public BigDecimal net() {
            return amount.subtract(cancelled);
        }
    }

    private static final DateTimeFormatter CSV_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Semicolon separated with a byte order mark, so that Excel opens it with umlauts and decimals intact. */
    public String toCsv(ZoneId zone) {
        StringBuilder csv = new StringBuilder("\uFEFFZeit;Tisch;Bedienung;Zahlmittel;Betrag;Storniert;Netto;Erhalten;Rückgeld\n");
        for (Line l : lines) {
            csv.append(CSV_TIME.format(l.paidAt().atZone(zone))).append(';')
                    .append(cell(l.tableLabel())).append(';')
                    .append(cell(l.waiterName())).append(';')
                    .append(cell(l.methodName())).append(';')
                    .append(money(l.amount())).append(';')
                    .append(money(l.cancelled())).append(';')
                    .append(money(l.net())).append(';')
                    .append(l.tendered() == null ? "" : money(l.tendered())).append(';')
                    .append(l.change() == null ? "" : money(l.change())).append('\n');
        }
        return csv.toString();
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String cell(String value) {
        String text = value == null ? "" : value;
        // quote values that could break the format or be taken for a formula by a spreadsheet
        if (text.contains(";") || text.contains("\"") || text.contains("\n")
                || text.startsWith("=") || text.startsWith("+") || text.startsWith("-") || text.startsWith("@")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
