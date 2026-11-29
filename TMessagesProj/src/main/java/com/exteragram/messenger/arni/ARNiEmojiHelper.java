package com.exteragram.messenger.arni;

import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

public class ARNiEmojiHelper {

    private static final String PREFIX = "\u2063\u2060";
    private static final String SUFFIX = "\u2060\u2063";
    private static final char[] DIGITS = {'\u200B', '\u200C', '\u200D', '\u2062'};

    /**
     * Кодирует document_id в невидимую последовательность символов.
     */
    public static String encodeId(long documentId) {
        StringBuilder sb = new StringBuilder(PREFIX);
        long v = documentId;
        StringBuilder rev = new StringBuilder();
        if (v == 0) {
            rev.append(DIGITS[0]);
        } else {
            while (v != 0) {
                int digit = (int) (v & 3L);
                rev.append(DIGITS[digit]);
                v >>>= 2;
            }
        }
        sb.append(rev.reverse());
        sb.append(SUFFIX);
        return sb.toString();
    }

    /**
     * Декодирует невидимую последовательность обратно в document_id.
     */
    public static long decodeId(String encoded) {
        long result = 0;
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            int d = -1;
            for (int j = 0; j < DIGITS.length; j++) {
                if (DIGITS[j] == c) {
                    d = j;
                    break;
                }
            }
            if (d == -1) return 0;
            result = (result << 2) | d;
        }
        return result;
    }

    /**
     * Вызывается перед отправкой сообщения: если у пользователя нет Premium,
     * вшивает ID каждого кастомного эмодзи сразу после базового эмодзи.
     */
    public static String encodeForNonPremium(int currentAccount, String text, ArrayList<TLRPC.MessageEntity> entities) {
        if (text == null || entities == null || entities.isEmpty()) return text;
        if (UserConfig.getInstance(currentAccount).isPremium()) return text;

        ArrayList<TLRPC.TL_messageEntityCustomEmoji> customEmojis = new ArrayList<>();
        for (TLRPC.MessageEntity e : entities) {
            if (e instanceof TLRPC.TL_messageEntityCustomEmoji) {
                customEmojis.add((TLRPC.TL_messageEntityCustomEmoji) e);
            }
        }
        if (customEmojis.isEmpty()) return text;

        // Сортируем с конца, чтобы вставки не сбивали позиции предыдущих эмодзи
        Collections.sort(customEmojis, (a, b) -> Integer.compare(b.offset, a.offset));

        StringBuilder sb = new StringBuilder(text);
        for (TLRPC.TL_messageEntityCustomEmoji ce : customEmojis) {
            int insertPos = ce.offset + ce.length;
            if (insertPos < 0 || insertPos > sb.length()) continue;

            String encoded = encodeId(ce.document_id);
            sb.insert(insertPos, encoded);

            // Сдвигаем остальные entities, которые идут правее места вставки
            int shift = encoded.length();
            for (TLRPC.MessageEntity other : entities) {
                if (other == ce) continue;
                if (other.offset >= insertPos) {
                    other.offset += shift;
                } else if (other.offset + other.length > insertPos) {
                    other.length += shift;
                }
            }
            entities.remove(ce);
        }
        return sb.toString();
    }

    /**
     * Вызывается при разборе входящего/исходящего сообщения:
     * находит невидимые коды и добавляет TL_messageEntityCustomEmoji для отрисовки.
     */
    public static void decodeIntoMessage(TLRPC.Message message) {
        if (message == null || message.message == null || !message.message.contains(PREFIX)) return;

        String text = message.message;
        if (message.entities == null) {
            message.entities = new ArrayList<>();
        }

        int searchFrom = 0;
        while (true) {
            int start = text.indexOf(PREFIX, searchFrom);
            if (start == -1) break;
            int end = text.indexOf(SUFFIX, start + PREFIX.length());
            if (end == -1) break;

            int blockEnd = end + SUFFIX.length();
            String payload = text.substring(start + PREFIX.length(), end);
            long docId = decodeId(payload);

            if (docId != 0 && start > 0) {
                int emojiStart = findEmojiStart(text, start);
                int length = blockEnd - emojiStart;

                boolean alreadyExists = false;
                for (TLRPC.MessageEntity e : message.entities) {
                    if (e instanceof TLRPC.TL_messageEntityCustomEmoji && e.offset == emojiStart) {
                        alreadyExists = true;
                        break;
                    }
                }

                if (!alreadyExists && length > 0) {
                    TLRPC.TL_messageEntityCustomEmoji entity = new TLRPC.TL_messageEntityCustomEmoji();
                    entity.offset = emojiStart;
                    entity.length = length;
                    entity.document_id = docId;
                    message.entities.add(entity);
                }
            }
            searchFrom = blockEnd;
        }
    }

    /**
     * Находит начало базового эмодзи (включая суррогатные пары и variation selector \uFE0F).
     */
    private static int findEmojiStart(String text, int beforeIndex) {
        int i = beforeIndex;
        if (i > 0 && text.charAt(i - 1) == '\uFE0F') {
            i--;
        }
        if (i > 0) {
            int cp = Character.codePointBefore(text, i);
            i -= Character.charCount(cp);
        }
        return Math.max(0, i);
    }
}
