package com.exteragram.messenger.arni;

import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;

public class ARNiEmojiHelper {

    private static final String PREFIX = "\u2063\u2060";
    private static final String SUFFIX = "\u2060\u2063";
    private static final String TAIL_GUARD = "\u2800";
    private static final char[] DIGITS = {'\u200B', '\u200C', '\u200D', '\u2062'};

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

        Collections.sort(customEmojis, (a, b) -> Integer.compare(b.offset, a.offset));

        StringBuilder sb = new StringBuilder(text);
        for (TLRPC.TL_messageEntityCustomEmoji ce : customEmojis) {
            int insertPos = ce.offset + ce.length;
            if (insertPos < 0 || insertPos > sb.length()) continue;

            String encoded = encodeId(ce.document_id);
            if (insertPos == sb.length()) {
                encoded += TAIL_GUARD;
            }
            sb.insert(insertPos, encoded);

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

    public static void decodeIntoMessage(TLRPC.Message message) {
        if (message == null || message.message == null || !message.message.contains(PREFIX)) return;

        if (message.entities == null) {
            message.entities = new ArrayList<>();
        }

        // Вырезаем скрытый код ТОЛЬКО у уже отправленных/полученных сообщений.
        // У локальных (id <= 0 или в процессе отправки) текст не трогаем, иначе на сервер улетит обычный эмодзи.
        boolean canStrip = message.id > 0 && message.send_state == 0;

        if (!canStrip) {
            String text = message.message;
            int searchFrom = 0;
            while (true) {
                int start = text.indexOf(PREFIX, searchFrom);
                if (start == -1) break;
                int end = text.indexOf(SUFFIX, start + PREFIX.length());
                if (end == -1) break;

                int blockEnd = end + SUFFIX.length();
                if (blockEnd < text.length() && text.charAt(blockEnd) == TAIL_GUARD.charAt(0)) {
                    blockEnd++;
                }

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
            return;
        }

        StringBuilder sb = new StringBuilder(message.message);
        int searchFrom = 0;
        while (true) {
            int start = sb.indexOf(PREFIX, searchFrom);
            if (start == -1) break;
            int end = sb.indexOf(SUFFIX, start + PREFIX.length());
            if (end == -1) break;

            int blockEnd = end + SUFFIX.length();
            if (blockEnd < sb.length() && sb.charAt(blockEnd) == TAIL_GUARD.charAt(0)) {
                blockEnd++;
            }

            String payload = sb.substring(start + PREFIX.length(), end);
            long docId = decodeId(payload);

            int removeLen = blockEnd - start;
            sb.delete(start, blockEnd);

            for (TLRPC.MessageEntity e : message.entities) {
                if (e.offset >= blockEnd) {
                    e.offset -= removeLen;
                } else if (e.offset + e.length > start) {
                    int overlap = Math.min(removeLen, (e.offset + e.length) - start);
                    e.length = Math.max(0, e.length - overlap);
                }
            }

            if (docId != 0 && start > 0) {
                int emojiStart = findEmojiStart(sb.toString(), start);
                int length = start - emojiStart;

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
            searchFrom = start;
        }

        message.message = sb.toString();
    }

    private static int findEmojiStart(String text, int beforeIndex) {
        int i = beforeIndex;
        while (i > 0) {
            if (text.charAt(i - 1) == '\uFE0F' || text.charAt(i - 1) == '\u20E3') {
                i--;
                continue;
            }
            int cp = Character.codePointBefore(text, i);
            i -= Character.charCount(cp);

            // Модификаторы цвета кожи (Fitzpatrick) и региональные флаги
            if ((cp >= 0x1F3FB && cp <= 0x1F3FF) || (cp >= 0x1F1E6 && cp <= 0x1F1FF)) {
                continue;
            }
            // Если перед символом стоит склейка ZWJ (\u200D) — идём дальше назад
            if (i > 0 && text.charAt(i - 1) == '\u200D') {
                i--;
                continue;
            }
            break;
        }
        return Math.max(0, i);
    }
}
