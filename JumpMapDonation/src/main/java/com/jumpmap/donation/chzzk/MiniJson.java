package com.jumpmap.donation.chzzk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 외부 라이브러리 없이 쓰는 아주 작은 JSON 파서.
 * 객체는 Map, 배열은 List, 숫자는 Long/Double, 문자열은 String, true/false 는 Boolean, null 은 null 입니다.
 */
public final class MiniJson {

    private final String s;
    private int i;

    private MiniJson(String s) {
        this.s = s;
    }

    /** 잘못된 JSON 이면 IllegalArgumentException. */
    public static Object parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("JSON 이 비어 있습니다");
        }
        MiniJson p = new MiniJson(text);
        p.skipWs();
        Object v = p.readValue();
        p.skipWs();
        if (p.i != p.s.length()) {
            throw p.error("JSON 끝에 불필요한 문자가 있습니다");
        }
        return v;
    }

    /**
     * 객체 하나를 읽습니다. 값이 "JSON 문자열 안에 한 번 더 감싸진" 경우(이중 인코딩)도 풀어서 읽습니다.
     * 객체가 아니면 null.
     */
    public static Map<String, Object> parseObjectLoose(String text) {
        Object v = parse(text);
        if (v instanceof String) {
            v = parse((String) v);
        }
        return asObject(v);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asObject(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    public static String getString(Map<String, Object> m, String key) {
        if (m == null) {
            return null;
        }
        Object v = m.get(key);
        return v == null ? null : String.valueOf(v);
    }

    /** 숫자 또는 숫자 문자열을 long 으로. 안 되면 null. */
    public static Long toLong(Object o) {
        if (o instanceof Number) {
            return ((Number) o).longValue();
        }
        if (o instanceof String) {
            String t = ((String) o).trim();
            try {
                return Long.parseLong(t);
            } catch (NumberFormatException e) {
                try {
                    return (long) Double.parseDouble(t);
                } catch (NumberFormatException e2) {
                    return null;
                }
            }
        }
        return null;
    }

    /** 문자열을 JSON 문자열 리터럴(따옴표 포함)로 만듭니다. */
    public static String quote(String text) {
        if (text == null) {
            return "null";
        }
        StringBuilder sb = new StringBuilder(text.length() + 2);
        sb.append('"');
        for (int k = 0; k < text.length(); k++) {
            char c = text.charAt(k);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    // ---------------------------------------------------------------- 파서 내부

    private Object readValue() {
        if (i >= s.length()) {
            throw error("예상치 못한 JSON 끝");
        }
        char c = s.charAt(i);
        switch (c) {
            case '{':
                return readObject();
            case '[':
                return readArray();
            case '"':
                return readString();
            case 't':
                expectWord("true");
                return Boolean.TRUE;
            case 'f':
                expectWord("false");
                return Boolean.FALSE;
            case 'n':
                expectWord("null");
                return null;
            default:
                return readNumber();
        }
    }

    private Map<String, Object> readObject() {
        i++; // {
        Map<String, Object> map = new LinkedHashMap<>();
        skipWs();
        if (peek() == '}') {
            i++;
            return map;
        }
        while (true) {
            skipWs();
            if (peek() != '"') {
                throw error("객체 키는 문자열이어야 합니다");
            }
            String key = readString();
            skipWs();
            expectChar(':');
            skipWs();
            map.put(key, readValue());
            skipWs();
            char c = next();
            if (c == ',') {
                continue;
            }
            if (c == '}') {
                return map;
            }
            throw error("객체에서 ',' 또는 '}' 가 필요합니다");
        }
    }

    private List<Object> readArray() {
        i++; // [
        List<Object> list = new ArrayList<>();
        skipWs();
        if (peek() == ']') {
            i++;
            return list;
        }
        while (true) {
            skipWs();
            list.add(readValue());
            skipWs();
            char c = next();
            if (c == ',') {
                continue;
            }
            if (c == ']') {
                return list;
            }
            throw error("배열에서 ',' 또는 ']' 가 필요합니다");
        }
    }

    private String readString() {
        i++; // 여는 따옴표
        StringBuilder sb = new StringBuilder();
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == '"') {
                return sb.toString();
            }
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (i >= s.length()) {
                break;
            }
            char e = s.charAt(i++);
            switch (e) {
                case '"':
                    sb.append('"');
                    break;
                case '\\':
                    sb.append('\\');
                    break;
                case '/':
                    sb.append('/');
                    break;
                case 'b':
                    sb.append('\b');
                    break;
                case 'f':
                    sb.append('\f');
                    break;
                case 'n':
                    sb.append('\n');
                    break;
                case 'r':
                    sb.append('\r');
                    break;
                case 't':
                    sb.append('\t');
                    break;
                case 'u':
                    if (i + 4 > s.length()) {
                        throw error("잘못된 \\u 이스케이프");
                    }
                    try {
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    } catch (NumberFormatException ex) {
                        throw error("잘못된 \\u 이스케이프");
                    }
                    i += 4;
                    break;
                default:
                    throw error("알 수 없는 이스케이프: \\" + e);
            }
        }
        throw error("문자열이 닫히지 않았습니다");
    }

    private Object readNumber() {
        int start = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
            i++;
        }
        if (start == i) {
            throw error("예상치 못한 문자 '" + s.charAt(i) + "'");
        }
        String t = s.substring(start, i);
        try {
            if (t.indexOf('.') >= 0 || t.indexOf('e') >= 0 || t.indexOf('E') >= 0) {
                return Double.valueOf(t);
            }
            return Long.valueOf(t);
        } catch (NumberFormatException e) {
            throw error("잘못된 숫자: " + t);
        }
    }

    private void skipWs() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
    }

    private char peek() {
        if (i >= s.length()) {
            throw error("예상치 못한 JSON 끝");
        }
        return s.charAt(i);
    }

    private char next() {
        char c = peek();
        i++;
        return c;
    }

    private void expectChar(char c) {
        if (next() != c) {
            throw error("'" + c + "' 가 필요합니다");
        }
    }

    private void expectWord(String w) {
        if (!s.startsWith(w, i)) {
            throw error("'" + w + "' 가 필요합니다");
        }
        i += w.length();
    }

    private IllegalArgumentException error(String msg) {
        return new IllegalArgumentException(msg + " (위치 " + i + ")");
    }
}
