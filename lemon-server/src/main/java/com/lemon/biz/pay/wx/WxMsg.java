package com.lemon.biz.pay.wx;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.StringReader;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * 消息推送内容：JSON 或 XML 统一解析成 Map（XML 的嵌套元素也变成 Map，值都是字符串），再用下面的方法取值。
 */
public final class WxMsg {

    private static final ObjectMapper JSON = new ObjectMapper();

    private WxMsg() {
    }

    public static boolean isJson(String body) {
        return body != null && body.stripLeading().startsWith("{");
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parse(String body) {
        if (body == null || body.isBlank()) {
            return Map.of();
        }
        try {
            if (isJson(body)) {
                return JSON.readValue(body, Map.class);
            }
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            // 防 XXE
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setExpandEntityReferences(false);
            Element root = f.newDocumentBuilder().parse(new InputSource(new StringReader(body))).getDocumentElement();
            return element(root);
        } catch (Exception e) {
            throw new IllegalArgumentException("推送内容无法解析", e);
        }
    }

    private static Map<String, Object> element(Element e) {
        Map<String, Object> m = new LinkedHashMap<>();
        NodeList children = e.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n instanceof Element c) {
                m.put(c.getTagName(), hasElementChild(c) ? element(c) : c.getTextContent());
            }
        }
        return m;
    }

    private static boolean hasElementChild(Element e) {
        NodeList children = e.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
    }

    public static String str(Object o) {
        if (o == null) {
            return null;
        }
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    public static Integer integer(Object o) {
        Long l = lng(o);
        return l == null ? null : l.intValue();
    }

    public static Long lng(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        String s = str(o);
        try {
            return s == null ? null : Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
