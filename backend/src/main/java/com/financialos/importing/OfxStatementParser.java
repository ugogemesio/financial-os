package com.financialos.importing;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class OfxStatementParser {
    private static final Pattern TRANSACTION_START = Pattern.compile("(?i)<STMTTRN\\s*>");
    private static final Pattern HEADER_VALUE = Pattern.compile("(?im)^([A-Z]+)\\s*[:=]\\s*([^\\r\\n]+)");
    private static final Pattern OFX_DATE = Pattern.compile("^(\\d{4})(\\d{2})(\\d{2})(?:(\\d{2})(\\d{2})(\\d{2})(?:\\.\\d+)?)?(?:\\[([+-]?\\d+):[^\\]]+])?.*$");

    public ParsedStatement parse(byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw invalid("OFX file is empty");
        String asciiHeader = new String(bytes, 0, Math.min(bytes.length, 4096), StandardCharsets.ISO_8859_1);
        String content = decode(bytes, asciiHeader);
        if (content.startsWith("\uFEFF")) content = content.substring(1);
        if (content.indexOf('\0') >= 0 || !content.toUpperCase(Locale.ROOT).contains("<OFX")) {
            throw invalid("File is not a supported OFX statement");
        }
        if (!content.toUpperCase(Locale.ROOT).contains("<BANKTRANLIST")
                && !content.toUpperCase(Locale.ROOT).contains("<CCSTMTRS")) {
            throw invalid("OFX statement has no bank or credit card transaction section");
        }

        List<OfxTransaction> transactions = parseTransactions(content);
        String currency = scalar(content, "CURDEF");
        if (currency != null) currency = currency.trim().toUpperCase(Locale.ROOT);
        String ledgerText = blockText(content, "LEDGERBAL");
        BigDecimal snapshotBalance = null;
        Instant snapshotAt = null;
        if (ledgerText != null) {
            String amountText = scalar(ledgerText, "BALAMT");
            String dateText = scalar(ledgerText, "DTASOF");
            if (amountText == null || dateText == null) throw invalid("OFX ledger balance needs BALAMT and DTASOF");
            snapshotBalance = parseAmount(amountText);
            snapshotAt = parseInstant(dateText);
        }
        if (transactions.isEmpty() && snapshotBalance == null) {
            throw invalid("OFX contains neither transactions nor a ledger balance");
        }
        return new ParsedStatement(List.copyOf(transactions), currency, snapshotBalance, snapshotAt,
                scalar(content, "ACCTID"), scalar(content, "BANKID"), scalar(content, "BRANCHID"));
    }

    private List<OfxTransaction> parseTransactions(String content) {
        List<OfxTransaction> result = new ArrayList<>();
        Matcher starts = TRANSACTION_START.matcher(content);
        List<Integer> indexes = new ArrayList<>();
        while (starts.find()) indexes.add(starts.start());
        for (int i = 0; i < indexes.size(); i++) {
            int start = indexes.get(i);
            int openingEnd = content.indexOf('>', start) + 1;
            int nextStart = i + 1 < indexes.size() ? indexes.get(i + 1) : content.length();
            Matcher closing = Pattern.compile("(?i)</STMTTRN\\s*>").matcher(content);
            int end = nextStart;
            if (closing.find(openingEnd) && closing.start() < nextStart) end = closing.end();
            String raw = content.substring(start, end);
            Map<String, String> fields = scalars(raw);
            String posted = fields.get("DTPOSTED");
            String amountText = fields.get("TRNAMT");
            String type = fields.get("TRNTYPE");
            String fitId = fields.get("FITID");
            if (posted == null || amountText == null || type == null) {
                result.add(OfxTransaction.invalid(raw, fields, "OFX_REQUIRED_FIELD_MISSING",
                        "OFX transaction needs TRNTYPE, DTPOSTED and TRNAMT"));
                continue;
            }
            try {
                LocalDate date = parseDate(posted);
                BigDecimal amount = parseAmount(amountText);
                if (amount.signum() == 0) throw invalid("OFX transaction amount cannot be zero");
                String memo = fields.getOrDefault("MEMO", "").trim();
                String name = fields.getOrDefault("NAME", "").trim();
                String description = memo.isBlank() ? name : memo;
                if (description.isBlank()) description = type.trim();
                LocalDate processedDate = fields.containsKey("DTUSER") ? parseDate(fields.get("DTUSER")) : null;
                result.add(new OfxTransaction(raw, fields, date, processedDate, description,
                        amount, type.trim().toUpperCase(Locale.ROOT), fitId == null ? null : fitId.trim(), null, null));
            } catch (IllegalArgumentException exception) {
                result.add(OfxTransaction.invalid(raw, fields, "OFX_TRANSACTION_INVALID", exception.getMessage()));
            }
        }
        return result;
    }

    private String decode(byte[] bytes, String header) {
        String declared = headerValue(header, "CHARSET");
        String xmlEncoding = headerValue(header, "ENCODING");
        String charsetName = null;
        if (declared != null && !declared.equalsIgnoreCase("NONE")) {
            charsetName = switch (declared.trim().toUpperCase(Locale.ROOT)) {
                case "1252", "WINDOWS-1252", "CP1252" -> "windows-1252";
                case "65001", "UTF-8", "UTF8" -> "UTF-8";
                case "8859-1", "ISO-8859-1", "LATIN1" -> "ISO-8859-1";
                case "USASCII", "ASCII" -> "US-ASCII";
                default -> throw invalid("Unsupported OFX character set");
            };
        } else if (xmlEncoding == null) {
            Matcher xml = Pattern.compile("(?i)encoding\\s*=\\s*['\"]([^'\"]+)['\"]").matcher(header);
            if (xml.find()) xmlEncoding = xml.group(1);
        }
        if (charsetName == null && xmlEncoding != null) {
            charsetName = switch (xmlEncoding.trim().toUpperCase(Locale.ROOT)) {
                case "UTF-8", "UTF8" -> "UTF-8";
                case "ISO-8859-1", "ISO8859-1", "LATIN1" -> "ISO-8859-1";
                case "WINDOWS-1252", "CP1252" -> "windows-1252";
                case "USASCII", "ASCII" -> "US-ASCII";
                default -> throw invalid("Unsupported OFX character encoding");
            };
        }
        Charset charset = charsetName == null ? StandardCharsets.UTF_8 : Charset.forName(charsetName);
        try {
            return charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw invalid("OFX text encoding is invalid");
        }
    }

    private String headerValue(String header, String key) {
        Matcher matcher = HEADER_VALUE.matcher(header);
        while (matcher.find()) if (matcher.group(1).equalsIgnoreCase(key)) return matcher.group(2).trim().replace("\"", "");
        return null;
    }

    private BigDecimal parseAmount(String text) {
        String value = unescape(text).trim();
        if (!value.matches("[+-]?[0-9]{1,15}(?:\\.[0-9]{1,4})?")) {
            throw invalid("OFX amount is outside NUMERIC(19,4) or has invalid syntax");
        }
        BigDecimal amount = new BigDecimal(value);
        if (amount.scale() > 4 || (long) amount.precision() - amount.scale() > 15) {
            throw invalid("OFX amount is outside NUMERIC(19,4)");
        }
        return amount;
    }

    private LocalDate parseDate(String text) {
        Matcher matcher = OFX_DATE.matcher(unescape(text).trim());
        if (!matcher.matches()) throw invalid("OFX date is invalid");
        return LocalDate.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)),
                Integer.parseInt(matcher.group(3)));
    }

    private Instant parseInstant(String text) {
        Matcher matcher = OFX_DATE.matcher(unescape(text).trim());
        if (!matcher.matches()) throw invalid("OFX balance observation date is invalid");
        int year = Integer.parseInt(matcher.group(1)); int month = Integer.parseInt(matcher.group(2));
        int day = Integer.parseInt(matcher.group(3));
        int hour = matcher.group(4) == null ? 0 : Integer.parseInt(matcher.group(4));
        int minute = matcher.group(5) == null ? 0 : Integer.parseInt(matcher.group(5));
        int second = matcher.group(6) == null ? 0 : Integer.parseInt(matcher.group(6));
        int offsetHours = matcher.group(7) == null ? 0 : Integer.parseInt(matcher.group(7));
        return LocalDateTime.of(year, month, day, hour, minute, second)
                .toInstant(ZoneOffset.ofHours(offsetHours));
    }

    private String scalar(String source, String tag) {
        Matcher m = Pattern.compile("(?is)<" + Pattern.quote(tag) + "\\s*>([^<]*)").matcher(source);
        return m.find() ? unescape(m.group(1)).trim() : null;
    }

    private Map<String, String> scalars(String source) {
        Map<String, String> result = new LinkedHashMap<>();
        Matcher m = Pattern.compile("(?is)<([A-Z][A-Z0-9_.:-]*)\\s*>([^<]*)").matcher(source);
        while (m.find()) {
            String tag = m.group(1).toUpperCase(Locale.ROOT);
            if (!tag.startsWith("/")) result.putIfAbsent(tag, unescape(m.group(2)).trim());
        }
        return Map.copyOf(result);
    }

    private String blockText(String source, String tag) {
        Matcher start = Pattern.compile("(?i)<" + Pattern.quote(tag) + "\\s*>").matcher(source);
        if (!start.find()) return null;
        int bodyStart = start.end();
        Matcher close = Pattern.compile("(?i)</" + Pattern.quote(tag) + "\\s*>").matcher(source);
        if (close.find(bodyStart)) return source.substring(bodyStart, close.start());
        int end = source.length();
        for (String parentEnd : List.of("</STMTRS", "</CCSTMTRS", "</OFX", "<AVAILBAL", "<BANKTRANLIST")) {
            int candidate = source.toUpperCase(Locale.ROOT).indexOf(parentEnd, bodyStart);
            if (candidate >= 0) end = Math.min(end, candidate);
        }
        return source.substring(bodyStart, end);
    }

    private String unescape(String value) {
        return value.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'");
    }
    private IllegalArgumentException invalid(String message) { return new IllegalArgumentException(message); }

    public record ParsedStatement(List<OfxTransaction> transactions, String currency, BigDecimal snapshotBalance,
            Instant snapshotObservedAt, String accountId, String bankId, String branchId) {}
    public record OfxTransaction(String raw, Map<String, String> fields, LocalDate date, LocalDate processedDate,
            String description, BigDecimal signedAmount, String transactionType, String fitId,
            String errorCode, String errorMessage) {
        static OfxTransaction invalid(String raw, Map<String, String> fields, String code, String message) {
            return new OfxTransaction(raw, fields, null, null, null, null, null, null, code, message);
        }
        public boolean valid() { return errorCode == null; }
    }
}
