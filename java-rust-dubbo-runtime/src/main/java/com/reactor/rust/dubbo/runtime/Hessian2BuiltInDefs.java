package com.reactor.rust.dubbo.runtime;

import java.util.Arrays;

/** Shared built-in Hessian2 class definitions encoded purely on-heap without touching direct buffers. */
final class Hessian2BuiltInDefs {
    static final String BIG_DECIMAL = "java.math.BigDecimal";
    static final String LOCAL_DATE_HANDLE =
            "com.alibaba.com.caucho.hessian.io.java8.LocalDateHandle";
    static final String LOCAL_TIME_HANDLE =
            "com.alibaba.com.caucho.hessian.io.java8.LocalTimeHandle";
    static final String LOCAL_DATE_TIME_HANDLE =
            "com.alibaba.com.caucho.hessian.io.java8.LocalDateTimeHandle";
    static final String REMOTE_THROWABLE = "java.lang.RuntimeException";

    static final String[] VALUE_FIELD = {"value"};
    static final String[] DATE_FIELDS = {"year", "month", "day"};
    static final String[] TIME_FIELDS = {"hour", "minute", "second", "nano"};
    static final String[] DATE_TIME_FIELDS = {"date", "time"};
    static final String[] REMOTE_THROWABLE_FIELDS = {"detailMessage", "cause", "remoteType"};

    static final byte[] BIG_DECIMAL_DEF = encodeClassDefinition(BIG_DECIMAL, VALUE_FIELD);
    static final byte[] LOCAL_DATE_DEF = encodeClassDefinition(LOCAL_DATE_HANDLE, DATE_FIELDS);
    static final byte[] LOCAL_TIME_DEF = encodeClassDefinition(LOCAL_TIME_HANDLE, TIME_FIELDS);
    static final byte[] LOCAL_DATE_TIME_DEF = encodeClassDefinition(LOCAL_DATE_TIME_HANDLE, DATE_TIME_FIELDS);
    static final byte[] REMOTE_THROWABLE_DEF = encodeClassDefinition(REMOTE_THROWABLE, REMOTE_THROWABLE_FIELDS);

    private Hessian2BuiltInDefs() {
    }

    static byte[] encodeClassDefinition(String typeName, String[] fields) {
        int estimate = 16 + typeName.length() * 3;
        for (String field : fields) {
            estimate += 4 + field.length() * 3;
        }
        ByteSink sink = new ByteSink(Math.max(64, estimate));
        sink.put((byte) 'C');
        sink.writeString(typeName);
        sink.writeInt(fields.length);
        for (String field : fields) {
            sink.writeString(field);
        }
        return sink.toByteArray();
    }

    private static final class ByteSink {
        private byte[] buf;
        private int pos;

        private ByteSink(int initialCapacity) {
            this.buf = new byte[initialCapacity];
        }

        private void ensure(int extra) {
            int required = pos + extra;
            if (required > buf.length) {
                int next = Math.max(required, buf.length * 2);
                buf = Arrays.copyOf(buf, next);
            }
        }

        private void put(byte value) {
            ensure(1);
            buf[pos++] = value;
        }

        private void writeInt(int value) {
            ensure(5);
            if (value >= -16 && value <= 47) {
                buf[pos++] = (byte) (value + 0x90);
            } else if (value >= -2048 && value <= 2047) {
                buf[pos++] = (byte) ((value >> 8) + 0xc8);
                buf[pos++] = (byte) value;
            } else if (value >= -262_144 && value <= 262_143) {
                buf[pos++] = (byte) ((value >> 16) + 0xd4);
                buf[pos++] = (byte) (value >> 8);
                buf[pos++] = (byte) value;
            } else {
                buf[pos++] = (byte) 'I';
                buf[pos++] = (byte) (value >> 24);
                buf[pos++] = (byte) (value >> 16);
                buf[pos++] = (byte) (value >> 8);
                buf[pos++] = (byte) value;
            }
        }

        private void writeString(String value) {
            if (value == null) {
                put((byte) 'N');
                return;
            }
            int remaining = value.length();
            int start = 0;
            while (remaining > 65_535) {
                writeStringChunk(value, start, 65_535, false);
                start += 65_535;
                remaining -= 65_535;
            }
            writeStringChunk(value, start, remaining, true);
        }

        private void writeStringChunk(String value, int start, int chars, boolean last) {
            ensure(3 + chars * 3);
            if (last && chars <= 31) {
                buf[pos++] = (byte) chars;
            } else if (last && chars <= 1023) {
                buf[pos++] = (byte) (0x30 + (chars >> 8));
                buf[pos++] = (byte) chars;
            } else {
                buf[pos++] = (byte) (last ? 'S' : 'R');
                buf[pos++] = (byte) (chars >> 8);
                buf[pos++] = (byte) chars;
            }
            int end = start + chars;
            for (int i = start; i < end; i++) {
                char c = value.charAt(i);
                if (c < 0x80) {
                    buf[pos++] = (byte) c;
                } else if (c < 0x800) {
                    buf[pos++] = (byte) (0xc0 | (c >> 6));
                    buf[pos++] = (byte) (0x80 | (c & 0x3f));
                } else {
                    buf[pos++] = (byte) (0xe0 | (c >> 12));
                    buf[pos++] = (byte) (0x80 | ((c >> 6) & 0x3f));
                    buf[pos++] = (byte) (0x80 | (c & 0x3f));
                }
            }
        }

        private byte[] toByteArray() {
            return Arrays.copyOf(buf, pos);
        }
    }
}
