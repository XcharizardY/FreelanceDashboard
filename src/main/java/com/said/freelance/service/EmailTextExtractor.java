package com.said.freelance.service;

import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.MimePart;

import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.Locale;

/**
 * Flattens an email part to text. Plain text is used as-is; HTML-only parts
 * are converted with the JDK's HTML parser so tags, entities, and table
 * markup do not hide "Amount paid" from the receipt parser. For a
 * multipart/alternative message the plain-text sibling is preferred, which
 * avoids parsing the same receipt twice.
 */
public final class EmailTextExtractor {

    private EmailTextExtractor() {}

    public static String extract(Part part) throws Exception {
        if (part == null) return "";

        Object content = part.getContent();
        if (content instanceof Multipart multipart) {
            return extractMultipart(contentType(part), multipart);
        }
        if (content instanceof String text) {
            return isHtml(contentType(part)) ? htmlToText(text) : text;
        }
        return "";
    }

    private static String contentType(Part part) throws MessagingException {
        String type = part.getContentType();
        if (type == null && part instanceof MimePart mimePart) {
            type = mimePart.getDataHandler().getContentType();
        }
        return type;
    }

    private static String extractMultipart(String contentType, Multipart multipart) throws Exception {
        boolean alternative = contentType != null
            && contentType.toLowerCase(Locale.ROOT).startsWith("multipart/alternative");

        if (alternative) {
            String plain = null;
            String html = null;
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart child = multipart.getBodyPart(i);
                if (child.isMimeType("text/plain")) {
                    plain = append(plain, extract(child));
                } else if (child.isMimeType("text/html")) {
                    html = append(html, extract(child));
                }
            }
            if (plain != null && !plain.isBlank()) return plain;
            if (html != null && !html.isBlank()) return html;
        }

        StringBuilder text = new StringBuilder();
        for (int i = 0; i < multipart.getCount(); i++) {
            BodyPart child = multipart.getBodyPart(i);
            if (child.isMimeType("text/plain") || child.isMimeType("text/html")
                    || child.getContent() instanceof Multipart) {
                text.append(extract(child)).append('\n');
            }
        }
        return text.toString();
    }

    private static String append(String existing, String next) {
        if (next == null || next.isBlank()) return existing;
        return existing == null ? next : existing + "\n" + next;
    }

    private static boolean isHtml(String contentType) {
        return contentType != null
            && contentType.toLowerCase(Locale.ROOT).startsWith("text/html");
    }

    /**
     * Renders HTML into readable text. Block elements become newlines, table
     * cells become spaces, and script/style/title content is dropped. A
     * malformed document falls back to a tag-stripping pass rather than
     * losing the whole receipt.
     */
    public static String htmlToText(String html) {
        if (html == null || html.isBlank()) return "";

        StringBuilder output = new StringBuilder(html.length());
        try (Reader reader = new StringReader(html)) {
            ParserDelegator parser = new ParserDelegator();
            parser.parse(reader, new HTMLEditorKit.ParserCallback() {
                private int suppressedDepth = 0;

                @Override
                public void handleText(char[] data, int pos) {
                    if (suppressedDepth == 0) {
                        output.append(data);
                    }
                }

                @Override
                public void handleStartTag(HTML.Tag tag, MutableAttributeSet attributes, int pos) {
                    if (tag == HTML.Tag.SCRIPT || tag == HTML.Tag.STYLE || tag == HTML.Tag.TITLE) {
                        suppressedDepth++;
                    } else if (tag == HTML.Tag.BR) {
                        newline(output);
                    } else if (tag == HTML.Tag.LI) {
                        newline(output);
                        output.append("- ");
                    } else if (tag.isBlock()) {
                        newline(output);
                    }
                }

                @Override
                public void handleEndTag(HTML.Tag tag, int pos) {
                    if (tag == HTML.Tag.SCRIPT || tag == HTML.Tag.STYLE || tag == HTML.Tag.TITLE) {
                        if (suppressedDepth > 0) suppressedDepth--;
                    } else if (tag == HTML.Tag.TD || tag == HTML.Tag.TH) {
                        output.append(' ');
                    } else if (tag.isBlock()) {
                        newline(output);
                    }
                }

                @Override
                public void handleSimpleTag(HTML.Tag tag, MutableAttributeSet attributes, int pos) {
                    if (tag == HTML.Tag.BR) {
                        newline(output);
                    }
                }
            }, true);
        } catch (IOException | RuntimeException e) {
            return fallback(html);
        }

        return normalize(output.toString());
    }

    private static void newline(StringBuilder output) {
        if (output.isEmpty()) return;
        if (output.charAt(output.length() - 1) != '\n') {
            output.append('\n');
        }
    }

    private static String normalize(String text) {
        return text.replace('\u00a0', ' ')
            .replaceAll("[\\t\\x0B\\f\\r]+", " ")
            .replaceAll(" {2,}", " ")
            .replaceAll(" *\\n *", "\n")
            .replaceAll("\\n{3,}", "\n\n")
            .trim();
    }

    private static String fallback(String html) {
        String text = html
            .replaceAll("(?is)<(script|style|title)[^>]*>.*?</\\1>", " ")
            .replaceAll("(?s)<[^>]+>", " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'");
        return normalize(text);
    }
}
