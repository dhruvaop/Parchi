package com.parchiflow.parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.util.UriUtils;

/**
 * 100% deterministic 12-language shorthand parser (no AI, no network, no state). Pure function over text + dictionary.
 * Pipeline: NFC -> control-char strip -> wa.me URL unwrap -> Indic digit folding -> segment split -> budget detection ->
 * catalog alias match (longest whole-token n-gram) -> quantity / fraction / modifier / multiplier -> unit resolution.
 */
public final class DeterministicParchiParser {

    public static final int MAX_CHARS = 4000;
    public static final int MAX_SEGMENTS = 50;
    public static final int MAX_TOKENS_PER_SEGMENT = 40;

    /** One parsed segment. qty/unit are null for budget lines and for lines without a quantity. */
    public record ParsedItem(String rawText, String normalizedText, String itemKey, String catalogName, String defaultUnit,
                             BigDecimal qty, String unit, boolean unitExplicit, BigDecimal budgetRupees, boolean matched,
                             String reason, List<String> itemTokens) {}

    private record CatalogItem(String key, String name, String defaultUnit) {}

    private final Map<Character, Character> digits = new HashMap<>();
    private final Map<String, BigDecimal> values = new HashMap<>();
    private final Map<String, BigDecimal[]> modifiers = new HashMap<>(); // {sign, operand}
    private final Map<String, BigDecimal> multipliers = new HashMap<>();
    private final Set<String> dozenTokens = new HashSet<>();
    private final Map<String, BigDecimal> phrases = new HashMap<>();   // multi-token quantity phrases
    private final Map<String, String> units = new HashMap<>();
    private final Set<String> ambiguous = new HashSet<>();
    private final Set<String> currencyNearMiss = new HashSet<>();
    private final Map<String, CatalogItem> aliasToItem = new HashMap<>();
    private final Map<String, List<String>> itemAliases = new HashMap<>();
    private int maxAliasTokens = 1;
    private final Pattern prefixBudget;
    private final Pattern suffixBudget;
    private static final Set<String> PAAV = Set.of("paav", "pao", "pav", "paw", "पाव", "পোয়া", "পাও", "poya", "கால்", "kaal",
            "పావు", "paavu", "પા", "પાવ", "ಕಾಲು", "kaalu", "കാൽ", "ਪਾ", "ਪਾਓ", "ପା", "ପାଆ", "quarter");
    private static final Set<String> CONJUNCTIONS = Set.of("और", "aur", "and", "आणि", "এবং", "ਅਤੇ", "અને", "மற்றும்", "మరియు", "ಮತ್ತು", "ଓ", "&");
    private static final Pattern WA_ME = Pattern.compile("^https?://(?:wa\\.me|api\\.whatsapp\\.com)/[^\\s]*?[?&]text=([^&\\s]*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("^\\d{1,6}(?:\\.\\d{1,3})?$");
    private static final Pattern FRACTION_SLASH = Pattern.compile("^(\\d{1,2})/(\\d{1,2})$");

    public DeterministicParchiParser() {
        this(DeterministicParchiParser.class.getResourceAsStream("/parser/multilang_dictionary.json"));
    }

    public DeterministicParchiParser(InputStream dictionary) {
        JsonNode d;
        try (InputStream in = dictionary) {
            d = new ObjectMapper().readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        d.get("digits").fields().forEachRemaining(e -> digits.put(e.getKey().charAt(0), e.getValue().asText().charAt(0)));
        d.get("tokenValues").fields().forEachRemaining(e -> {
            String k = norm(e.getKey());
            if (k.contains(" ")) phrases.put(k, e.getValue().decimalValue()); else values.put(k, e.getValue().decimalValue());
        });
        d.get("modifiers").fields().forEachRemaining(e -> modifiers.put(norm(e.getKey()), new BigDecimal[] {
                e.getValue().get("op").asText().equals("sub") ? BigDecimal.ONE.negate() : BigDecimal.ONE, e.getValue().get("operand").decimalValue()}));
        d.get("multipliers").fields().forEachRemaining(e -> {
            multipliers.put(norm(e.getKey()), e.getValue().get("multiplier").decimalValue());
            if (e.getValue().has("unit")) dozenTokens.add(norm(e.getKey()));
        });
        d.get("phraseOverrides").fields().forEachRemaining(e -> phrases.put(norm(e.getKey()), e.getValue().decimalValue()));
        d.get("unitAliases").fields().forEachRemaining(e -> units.put(norm(e.getKey()), e.getValue().asText()));
        d.get("ambiguousGeneric").forEach(n -> ambiguous.add(norm(n.asText())));
        if (d.has("currencyNearMiss")) d.get("currencyNearMiss").forEach(n -> currencyNearMiss.add(norm(n.asText())));
        for (JsonNode it : d.get("items")) {
            CatalogItem ci = new CatalogItem(it.get("itemKey").asText(), it.get("name").asText(), it.get("defaultUnit").asText());
            List<String> al = new ArrayList<>();
            for (JsonNode a : it.get("aliases")) {
                String k = String.join(" ", tokens(norm(a.asText())));
                aliasToItem.putIfAbsent(k, ci);
                al.add(k);
                maxAliasTokens = Math.max(maxAliasTokens, k.split(" ").length);
            }
            al.add(norm(ci.key().replace('_', ' ')));
            itemAliases.put(ci.key(), al);
        }
        prefixBudget = Pattern.compile(d.get("budget").get("prefix").asText());
        suffixBudget = Pattern.compile(d.get("budget").get("suffix").asText());
    }

    /** All catalog aliases (normalized) for an itemKey, plus the key itself with spaces. */
    public List<String> aliasesOf(String itemKey) {
        return itemAliases.getOrDefault(itemKey, List.of());
    }

    public String catalogName(String itemKey) {
        for (CatalogItem c : aliasToItem.values()) if (c.key().equals(itemKey)) return c.name();
        return null;
    }

    // ------------------------------------------------------------------ normalisation

    /** NFC + lowercase. */
    public static String norm(String s) {
        if (s == null) return "";
        String stripped = s.replace("\u200C", "").replace("\u200D", "");
        return Normalizer.normalize(stripped, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).trim();
    }

    /** NFC, strip control chars (keeps newlines), unwrap wa.me URL, cap length. */
    public String clean(String raw) {
        if (raw == null) return "";
        if (raw.length() > MAX_CHARS * 3) throw new IllegalArgumentException("text too long");
        String s = Normalizer.normalize(raw.replace("\u200C", "").replace("\u200D", ""), Normalizer.Form.NFC);
        Matcher wa = WA_ME.matcher(s.trim());
        if (wa.find()) {
            try {
                s = Normalizer.normalize(UriUtils.decode(wa.group(1), StandardCharsets.UTF_8), Normalizer.Form.NFC);
            } catch (IllegalArgumentException ignored) {
                // malformed escape: parse the raw text instead
            }
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\r') continue;
            if (c == '\n') { sb.append('\n'); continue; }
            if (Character.isISOControl(c) || c == '\u200B' || c == '\uFEFF' || c == '\u2028' || c == '\u2029') { sb.append(' '); continue; }
            if (Character.isSurrogate(c) && !(Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1)))
                    && !(Character.isLowSurrogate(c) && i > 0 && Character.isHighSurrogate(s.charAt(i - 1)))) {
                sb.append(' ');
                continue;
            }
            Character d = digits.get(c);
            sb.append(d != null ? d : c);
        }
        if (sb.length() > MAX_CHARS) throw new IllegalArgumentException("text too long");
        return sb.toString();
    }

    /** Split into segments on newline, '+', ';', '|', and ',' not between digits, plus whole-word conjunctions. */
    public List<String> segments(String cleaned) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < cleaned.length(); i++) {
            char c = cleaned.charAt(i);
            boolean split = c == '\n' || c == '+' || c == ';' || c == '|' || c == '।';
            if (c == ',') {
                boolean digitBefore = i > 0 && Character.isDigit(cleaned.charAt(i - 1));
                boolean digitAfter = i + 1 < cleaned.length() && Character.isDigit(cleaned.charAt(i + 1));
                split = !(digitBefore && digitAfter);
            }
            if (split) { flushConj(cur.toString(), out); cur.setLength(0); } else cur.append(c);
        }
        flushConj(cur.toString(), out);
        return out;
    }

    private static void flushConj(String seg, List<String> out) {
        List<String> part = new ArrayList<>();
        for (String t : seg.trim().split("\\s+")) {
            if (CONJUNCTIONS.contains(t.toLowerCase(Locale.ROOT))) {
                if (!part.isEmpty()) out.add(String.join(" ", part));
                part.clear();
            } else if (!t.isEmpty()) part.add(t);
        }
        if (!part.isEmpty()) out.add(String.join(" ", part));
    }

    /** Lowercased tokens with digit/letter boundaries split ("2kg" -> "2 kg", "₹50" -> "₹ 50") and edge punctuation trimmed. */
    static List<String> tokens(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (i > 0) {
                char p = s.charAt(i - 1);
                boolean pd = Character.isDigit(p), cd = Character.isDigit(c);
                if ((pd && !cd && c != '.' && c != ',' && c != '/' && !Character.isWhitespace(c))
                        || (cd && !pd && p != '.' && p != ',' && p != '/' && !Character.isWhitespace(p))) sb.append(' ');
            }
            sb.append(c);
        }
        List<String> out = new ArrayList<>();
        for (String t : sb.toString().toLowerCase(Locale.ROOT).split("\\s+")) {
            String x = t.replaceAll("^[\\p{Punct}&&[^₹/]]+", "").replaceAll("[\\p{Punct}&&[^./]]+$|(?<!\\p{L})\\.$|[!?:\"'()]+$", "");
            if (x.endsWith(".") && !x.matches(".*\\p{L}\\..*\\p{L}.*") && !x.equals("rs.") && x.length() > 1 && !x.matches(".*[^\\x00-\\x7F]\\.$")) {
                x = x.substring(0, x.length() - 1);
            }
            if (!x.isEmpty() && !x.equals("-") && !x.equals("–")) out.add(x);
        }
        return out;
    }

    // ------------------------------------------------------------------ parse

    /** Corpus semantics: segments with no item, no quantity and no budget (greetings, sign-offs) are dropped. */
    public List<ParsedItem> parse(String raw) {
        return parse(raw, false);
    }

    /** includeIgnored=true keeps no-item segments (reason "no_item") so callers can show them as notes. */
    public List<ParsedItem> parse(String raw, boolean includeIgnored) {
        String cleaned = clean(raw);
        List<String> segs = segments(cleaned);
        if (segs.size() > MAX_SEGMENTS) throw new IllegalArgumentException("too many lines (max " + MAX_SEGMENTS + ")");
        List<ParsedItem> out = new ArrayList<>();
        for (String seg : segs) {
            ParsedItem p = parseSegment(seg);
            if (p != null && (includeIgnored || !"no_item".equals(p.reason()))) out.add(p);
        }
        return out;
    }

    ParsedItem parseSegment(String segment) {
        String rawText = segment.trim();
        if (rawText.isEmpty()) return null;
        // Budget detection on the spaced, lowercased segment.
        String spaced = String.join(" ", tokensKeepPunct(rawText));
        BigDecimal budget = null;
        for (Pattern p : new Pattern[] {prefixBudget, suffixBudget}) {
            Matcher m = p.matcher(spaced);
            if (m.find()) {
                try {
                    budget = new BigDecimal(m.group(1));
                } catch (NumberFormatException e) {
                    continue;
                }
                spaced = (spaced.substring(0, m.start()) + " " + spaced.substring(m.end())).trim();
                break;
            }
        }
        List<String> toks = tokens(spaced);
        if (toks.size() > MAX_TOKENS_PER_SEGMENT) toks = toks.subList(0, MAX_TOKENS_PER_SEGMENT);

        // 1) catalog item: longest whole-token n-gram.
        int bestStart = -1, bestLen = 0;
        CatalogItem item = null;
        for (int len = Math.min(maxAliasTokens, toks.size()); len >= 1 && item == null; len--) {
            for (int s = 0; s + len <= toks.size(); s++) {
                CatalogItem ci = aliasToItem.get(String.join(" ", toks.subList(s, s + len)));
                if (ci != null) { item = ci; bestStart = s; bestLen = len; break; }
            }
        }
        List<String> rest = new ArrayList<>();
        List<String> itemTokens = new ArrayList<>();
        for (int i = 0; i < toks.size(); i++) {
            if (item != null && i >= bestStart && i < bestStart + bestLen) itemTokens.add(toks.get(i)); else rest.add(toks.get(i));
        }

        // 2) quantity + unit from the remaining tokens.
        BigDecimal qty = null;
        String unit = null;
        boolean explicitUnit = false, impliedKg = false, impliedPcs = false, fractionWord = false;
        List<String> leftover = new ArrayList<>();
        if (budget == null) {
            int i = 0;
            while (i < rest.size() && qty == null) {
                int start = i;
                BigDecimal value = null;
                BigDecimal[] mod = null;
                boolean consumed = false;
                while (i < rest.size()) {
                    String t = rest.get(i);
                    String two = i + 1 < rest.size() ? t + " " + rest.get(i + 1) : null;
                    if (value == null && two != null && phrases.containsKey(two)) {
                        value = phrases.get(two);
                        fractionWord = true;
                        if (PAAV.contains(rest.get(i + 1))) impliedKg = true;
                        i += 2; consumed = true; continue;
                    }
                    if (value == null && mod == null && modifiers.containsKey(t) && i + 1 < rest.size() && numeric(rest.get(i + 1)) != null) {
                        mod = modifiers.get(t); i++; consumed = true; continue;
                    }
                    BigDecimal v = numeric(t);
                    if (v != null) {
                        if (value == null) {
                            value = mod == null ? v : v.add(mod[0].multiply(mod[1]));
                            if (!NUMBER.matcher(t).matches()) fractionWord = true;
                            if (PAAV.contains(t)) impliedKg = true;
                            i++; consumed = true; continue;
                        }
                        if (PAAV.contains(t)) { value = value.multiply(new BigDecimal("0.25")); impliedKg = true; i++; continue; }
                        break;
                    }
                    if (multipliers.containsKey(t)) {
                        value = (value == null ? BigDecimal.ONE : value).multiply(multipliers.get(t));
                        if (dozenTokens.contains(t)) impliedPcs = true;
                        i++; consumed = true; continue;
                    }
                    break;
                }
                if (consumed && value != null) {
                    qty = value;
                    if (i < rest.size() && units.containsKey(rest.get(i))) {
                        unit = units.get(rest.get(i));
                        explicitUnit = true;
                        i++;
                    }
                    while (i < rest.size()) leftover.add(rest.get(i++));
                } else {
                    leftover.add(rest.get(start));
                    i = start + 1;
                }
            }
            if (qty == null) leftover = rest;
        } else {
            leftover = rest;
        }
        // Drop stray unit words and postposition markers from the leftover item text.
        List<String> words = new ArrayList<>();
        for (String w : leftover) {
            if (!units.containsKey(w) || item != null) words.add(w);
        }
        if (item == null) itemTokens = words;

        if (item == null && qty == null && budget == null) {
            boolean anyAmb = words.stream().anyMatch(ambiguous::contains);
            if (!anyAmb) {
                return new ParsedItem(rawText, String.join(" ", toks), null, null, null, null, null, false, null, false, "no_item", itemTokens);
            }
        }
        boolean nearCurrency = leftover.stream().anyMatch(currencyNearMiss::contains) || words.stream().anyMatch(currencyNearMiss::contains);
        String reason = null;
        if (nearCurrency && !explicitUnit) {
            qty = null;
            unit = null;
            reason = "unrecognized_currency";
        } else if (qty != null && !explicitUnit) {
            if (impliedPcs) unit = "PCS";
            else if (impliedKg) unit = "KG";
            else if (item != null) unit = item.defaultUnit().equals("G") && fractionWord ? "KG" : item.defaultUnit();
        }
        if (impliedPcs && explicitUnit && unit != null && !unit.equals("PCS") && !unit.equals("PKT")) unit = "PCS";
        if (reason == null && item == null) {
            reason = words.stream().anyMatch(ambiguous::contains) ? "ambiguous_generic" : "not_in_catalog";
        }
        return new ParsedItem(rawText, String.join(" ", toks), item == null ? null : item.key(), item == null ? null : item.name(),
                item == null ? null : item.defaultUnit(), qty == null ? null : qty.stripTrailingZeros(), unit, explicitUnit,
                budget == null ? null : budget.stripTrailingZeros(), item != null, reason, itemTokens);
    }

    /** Lowercased, digit/letter-split tokens that KEEP punctuation (needed by the budget regexes: "rs.", "/-", "₹"). */
    private static List<String> tokensKeepPunct(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (i > 0) {
                char p = s.charAt(i - 1);
                boolean pd = Character.isDigit(p), cd = Character.isDigit(c);
                if ((pd && !cd && c != '.' && c != '/' && !Character.isWhitespace(c)) || (cd && !pd && p != '.' && !Character.isWhitespace(p))) {
                    sb.append(' ');
                }
            }
            sb.append(c);
        }
        List<String> out = new ArrayList<>();
        for (String t : sb.toString().toLowerCase(Locale.ROOT).split("\\s+")) if (!t.isEmpty()) out.add(t);
        return out;
    }

    private BigDecimal numeric(String t) {
        if (NUMBER.matcher(t).matches()) return new BigDecimal(t);
        Matcher f = FRACTION_SLASH.matcher(t);
        if (f.matches() && !f.group(2).equals("0")) {
            return new BigDecimal(f.group(1)).divide(new BigDecimal(f.group(2)), 3, java.math.RoundingMode.HALF_UP);
        }
        return values.get(t);
    }

    /** Iterates every catalog alias (for tests). */
    public Iterator<String> aliasIterator() {
        return aliasToItem.keySet().iterator();
    }
}
