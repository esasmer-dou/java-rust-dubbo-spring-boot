package com.reactor.rust.dubbo.runtime;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;

public final class Hessian2Output {
    private static final String BIG_DECIMAL = "java.math.BigDecimal";
    private static final String LOCAL_DATE_HANDLE =
            "com.alibaba.com.caucho.hessian.io.java8.LocalDateHandle";
    private static final String LOCAL_TIME_HANDLE =
            "com.alibaba.com.caucho.hessian.io.java8.LocalTimeHandle";
    private static final String LOCAL_DATE_TIME_HANDLE =
            "com.alibaba.com.caucho.hessian.io.java8.LocalDateTimeHandle";
    private static final String[] VALUE_FIELD = {"value"};
    private static final String[] DATE_FIELDS = {"year", "month", "day"};
    private static final String[] TIME_FIELDS = {"hour", "minute", "second", "nano"};
    private static final String[] DATE_TIME_FIELDS = {"date", "time"};
    private static final String REMOTE_THROWABLE = "java.lang.RuntimeException";
    private static final String[] REMOTE_THROWABLE_FIELDS = {"detailMessage", "cause", "remoteType"};
    private static final byte[] BIG_DECIMAL_DEF = encodeClassDefinition(BIG_DECIMAL, VALUE_FIELD);
    private static final byte[] LOCAL_DATE_DEF = encodeClassDefinition(LOCAL_DATE_HANDLE, DATE_FIELDS);
    private static final byte[] LOCAL_TIME_DEF = encodeClassDefinition(LOCAL_TIME_HANDLE, TIME_FIELDS);
    private static final byte[] LOCAL_DATE_TIME_DEF = encodeClassDefinition(LOCAL_DATE_TIME_HANDLE, DATE_TIME_FIELDS);
    private static final byte[] REMOTE_THROWABLE_DEF = encodeClassDefinition(REMOTE_THROWABLE, REMOTE_THROWABLE_FIELDS);
    private static final int MAX_REMOTE_CAUSE_DEPTH = 8;
    private static final int MAX_REMOTE_MESSAGE_CHARS = 4096;
    private static final int MAX_REMOTE_TYPE_CHARS = 512;

    private ByteBuffer buffer;
    private long nativeHandle;
    private String[] classTypes = new String[8];
    private String[][] classFields = new String[8][];
    private byte[] stringScratch;
    private int classCount;

    public Hessian2Output() {
    }

    public void attach(ByteBuffer target, long responseHandle) {
        if (target == null || !target.isDirect()) {
            throw new IllegalArgumentException("Hessian output requires a direct ByteBuffer");
        }
        clearClassDefinitions();
        if (target.order() != ByteOrder.BIG_ENDIAN) {
            target.order(ByteOrder.BIG_ENDIAN);
        }
        buffer = target;
        buffer.clear();
        nativeHandle = responseHandle;
    }

    public void detach() {
        buffer = null;
        nativeHandle = 0;
        clearClassDefinitions();
    }

    public int position() {
        requireAttached();
        return buffer.position();
    }

    public void rewind(int position) {
        requireAttached();
        if (position < 0 || position > buffer.position()) {
            throw new IllegalArgumentException("invalid Hessian output rewind position: " + position);
        }
        buffer.position(position);
        clearClassDefinitions();
    }

    public ByteBuffer buffer() {
        requireAttached();
        return buffer;
    }

    public void writeNull() {
        put((byte) 'N');
    }

    public void writeBoolean(boolean value) {
        put((byte) (value ? 'T' : 'F'));
    }

    public void writeInt(int value) {
        ensure(5);
        if (value >= -16 && value <= 47) {
            buffer.put((byte) (value + 0x90));
        } else if (value >= -2048 && value <= 2047) {
            buffer.put((byte) ((value >> 8) + 0xc8));
            buffer.put((byte) value);
        } else if (value >= -262_144 && value <= 262_143) {
            buffer.put((byte) ((value >> 16) + 0xd4));
            buffer.put((byte) (value >> 8));
            buffer.put((byte) value);
        } else {
            buffer.put((byte) 'I').putInt(value);
        }
    }

    public void writeLong(long value) {
        ensure(9);
        if (value >= -8 && value <= 15) {
            buffer.put((byte) (value + 0xe0));
        } else if (value >= -2048 && value <= 2047) {
            buffer.put((byte) ((value >> 8) + 0xf8));
            buffer.put((byte) value);
        } else if (value >= -262_144 && value <= 262_143) {
            buffer.put((byte) ((value >> 16) + 0x3c));
            buffer.put((byte) (value >> 8));
            buffer.put((byte) value);
        } else if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
            buffer.put((byte) 0x59).putInt((int) value);
        } else {
            buffer.put((byte) 'L').putLong(value);
        }
    }

    public void writeDouble(double value) {
        ensure(9);
        if (value == 0.0d) {
            buffer.put((byte) 0x5b);
        } else if (value == 1.0d) {
            buffer.put((byte) 0x5c);
        } else if (value == Math.rint(value) && value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE) {
            buffer.put((byte) 0x5d).put((byte) value);
        } else if (value == Math.rint(value) && value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) {
            buffer.put((byte) 0x5e).putShort((short) value);
        } else {
            // Full doubles are interoperable with Java and older Reactor readers.
            buffer.put((byte) 'D').putDouble(value);
        }
    }

    /** Single-unit Hessian string without allocating a temporary Java String. */
    public void writeChar(char value) {
        ensure(4);
        buffer.put((byte) 1);
        if (value < 0x80) {
            buffer.put((byte) value);
        } else if (value < 0x800) {
            buffer.put((byte) (0xc0 | (value >> 6)));
            buffer.put((byte) (0x80 | (value & 0x3f)));
        } else {
            buffer.put((byte) (0xe0 | (value >> 12)));
            buffer.put((byte) (0x80 | ((value >> 6) & 0x3f)));
            buffer.put((byte) (0x80 | (value & 0x3f)));
        }
    }

    public void writeString(String value) {
        if (value == null) {
            writeNull();
            return;
        }
        int remaining = value.length();
        if (remaining <= 65_535) {
            writeStringChunk(value, 0, remaining, true);
            return;
        }
        writeMultiChunkStringSlow(value, remaining);
    }

    private void writeMultiChunkStringSlow(String value, int remaining) {
        int start = 0;
        while (remaining > 65_535) {
            writeStringChunk(value, start, 65_535, false);
            start += 65_535;
            remaining -= 65_535;
        }
        writeStringChunk(value, start, remaining, true);
    }

    public void writeBinary(byte[] value) {
        if (value == null) {
            writeNull();
            return;
        }
        int offset = 0;
        while (value.length - offset > 65_535) {
            ensure(65_538);
            buffer.put((byte) 'A').putShort((short) 65_535);
            buffer.put(value, offset, 65_535);
            offset += 65_535;
        }
        int remaining = value.length - offset;
        ensure(remaining + 3);
        if (remaining <= 15) {
            buffer.put((byte) (0x20 + remaining));
        } else if (remaining <= 1023) {
            buffer.put((byte) (0x34 + (remaining >> 8))).put((byte) remaining);
        } else {
            buffer.put((byte) 'B').putShort((short) remaining);
        }
        buffer.put(value, offset, remaining);
    }

    public void writeListStart(int size) {
        if (size < 0) {
            throw new IllegalArgumentException("list size must not be negative");
        }
        if (size <= 7) {
            put((byte) (0x78 + size));
        } else {
            put((byte) 'X');
            writeInt(size);
        }
    }

    public int writeDeferredListStart() {
        ensure(6);
        buffer.put((byte) 'X');
        buffer.put((byte) 'I');
        int lengthOffset = buffer.position();
        buffer.putInt(0);
        return lengthOffset;
    }

    public void completeDeferredList(int lengthOffset, int size) {
        requireAttached();
        if (size < 0) {
            throw new IllegalArgumentException("list size must not be negative");
        }
        if (lengthOffset < 2 || lengthOffset + Integer.BYTES > buffer.position()) {
            throw new IllegalArgumentException("invalid deferred list length offset: " + lengthOffset);
        }
        buffer.putInt(lengthOffset, size);
    }

    public void writeMapStart() {
        put((byte) 'H');
    }

    public void writeMapEnd() {
        put((byte) 'Z');
    }

    public void writeObjectStart(String typeName, String[] fields) {
        int classRef = findClass(typeName, fields);
        if (classRef < 0) {
            put((byte) 'C');
            writeString(typeName);
            writeInt(fields.length);
            for (String field : fields) {
                writeString(field);
            }
            classRef = addClass(typeName, fields);
        }
        if (classRef <= 15) {
            put((byte) (0x60 + classRef));
        } else {
            put((byte) 'O');
            writeInt(classRef);
        }
    }

    /** Writes a pre-encoded canonical Hessian2 {@code 'C'} class definition in a single bulk put. */
    public void writeObjectStart(String typeName, String[] fields, byte[] canonicalDef) {
        int classRef = findClass(typeName, fields);
        if (classRef < 0) {
            ensure(canonicalDef.length + 5);
            buffer.put(canonicalDef);
            classRef = addClass(typeName, fields);
        }
        if (classRef <= 15) {
            put((byte) (0x60 + classRef));
        } else {
            put((byte) 'O');
            writeInt(classRef);
        }
    }

    /** Pre-encodes the canonical Hessian2 {@code 'C'} class definition header for startup reuse. */
    public static byte[] encodeClassDefinition(String typeName, String[] fields) {
        int estimate = 16 + typeName.length() * 3;
        for (String field : fields) {
            estimate += 4 + field.length() * 3;
        }
        ByteBuffer direct = ByteBuffer.allocateDirect(Math.max(64, estimate));
        Hessian2Output scratch = new Hessian2Output();
        scratch.attach(direct, 0L);
        scratch.put((byte) 'C');
        scratch.writeString(typeName);
        scratch.writeInt(fields.length);
        for (String field : fields) {
            scratch.writeString(field);
        }
        int length = scratch.position();
        byte[] encoded = new byte[length];
        direct.flip();
        direct.get(encoded);
        scratch.detach();
        return encoded;
    }

    public void writeBigDecimal(BigDecimal value) {
        if (value == null) {
            writeNull();
            return;
        }
        writeObjectStart(BIG_DECIMAL, VALUE_FIELD, BIG_DECIMAL_DEF);
        writeString(value.toString());
    }

    public void writeDate(Date value) {
        if (value == null) {
            writeNull();
            return;
        }
        ensure(9);
        buffer.put((byte) 'J').putLong(value.getTime());
    }

    public void writeLocalDate(LocalDate value) {
        if (value == null) {
            writeNull();
            return;
        }
        writeObjectStart(LOCAL_DATE_HANDLE, DATE_FIELDS, LOCAL_DATE_DEF);
        writeInt(value.getYear());
        writeInt(value.getMonthValue());
        writeInt(value.getDayOfMonth());
    }

    public void writeLocalTime(LocalTime value) {
        if (value == null) {
            writeNull();
            return;
        }
        writeObjectStart(LOCAL_TIME_HANDLE, TIME_FIELDS, LOCAL_TIME_DEF);
        writeInt(value.getHour());
        writeInt(value.getMinute());
        writeInt(value.getSecond());
        writeInt(value.getNano());
    }

    public void writeLocalDateTime(LocalDateTime value) {
        if (value == null) {
            writeNull();
            return;
        }
        writeObjectStart(LOCAL_DATE_TIME_HANDLE, DATE_TIME_FIELDS, LOCAL_DATE_TIME_DEF);
        writeLocalDate(value.toLocalDate());
        writeLocalTime(value.toLocalTime());
    }

    /** Writes a bounded Throwable shape that both Hessian Lite and this runtime can decode. */
    public void writeRemoteThrowable(Throwable value) {
        if (value == null) {
            throw new IllegalArgumentException("remote Throwable must not be null");
        }
        writeRemoteThrowable(value, 0);
    }

    private void writeRemoteThrowable(Throwable value, int depth) {
        writeObjectStart(REMOTE_THROWABLE, REMOTE_THROWABLE_FIELDS, REMOTE_THROWABLE_DEF);
        writeString(truncate(value.getMessage(), MAX_REMOTE_MESSAGE_CHARS));
        Throwable cause = value.getCause();
        if (cause == null || cause == value || depth + 1 >= MAX_REMOTE_CAUSE_DEPTH) {
            writeNull();
        } else {
            writeRemoteThrowable(cause, depth + 1);
        }
        writeString(truncate(value.getClass().getName(), MAX_REMOTE_TYPE_CHARS));
    }

    public void writeDynamic(Object value) {
        if (value == null) {
            writeNull();
        } else if (value instanceof Boolean current) {
            writeBoolean(current);
        } else if (value instanceof Byte current) {
            writeInt(current);
        } else if (value instanceof Short current) {
            writeInt(current);
        } else if (value instanceof Integer current) {
            writeInt(current);
        } else if (value instanceof Long current) {
            writeLong(current);
        } else if (value instanceof Float current) {
            writeDouble(current);
        } else if (value instanceof Double current) {
            writeDouble(current);
        } else if (value instanceof Character current) {
            writeChar(current);
        } else if (value instanceof String current) {
            writeString(current);
        } else if (value instanceof byte[] current) {
            writeBinary(current);
        } else if (value instanceof BigDecimal current) {
            writeBigDecimal(current);
        } else if (value instanceof Date current) {
            writeDate(current);
        } else if (value instanceof LocalDate current) {
            writeLocalDate(current);
        } else if (value instanceof LocalTime current) {
            writeLocalTime(current);
        } else if (value instanceof LocalDateTime current) {
            writeLocalDateTime(current);
        } else if (value instanceof Object[] current) {
            writeListStart(current.length);
            for (Object item : current) {
                writeDynamic(item);
            }
        } else if (value instanceof DubboStreamingList<?> current) {
            int lengthOffset = writeDeferredListStart();
            int size = 0;
            try (current) {
                var iterator = current.streamingIterator();
                while (iterator.hasNext()) {
                    writeDynamic(iterator.next());
                    size = Math.incrementExact(size);
                }
                completeDeferredList(lengthOffset, size);
            }
        } else if (value instanceof List<?> current) {
            writeListStart(current.size());
            for (Object item : current) {
                writeDynamic(item);
            }
        } else if (value instanceof Map<?, ?> current) {
            writeMapStart();
            for (Map.Entry<?, ?> entry : current.entrySet()) {
                writeDynamic(entry.getKey());
                writeDynamic(entry.getValue());
            }
            writeMapEnd();
        } else if (value instanceof DynamicDubboObject current) {
            String[] fields = current.fields().keySet().toArray(String[]::new);
            writeObjectStart(current.typeName(), fields);
            for (String field : fields) {
                writeDynamic(current.fields().get(field));
            }
        } else {
            throw new DubboCodecException("Unsupported dynamic Dubbo value type: "
                    + value.getClass().getName());
        }
    }

    /** Fixed-width slots for the opt-in generated native argument plan, not Hessian wire bytes. */
    public boolean writeNativePresent(boolean present) {
        put((byte) (present ? 1 : 0));
        return present;
    }

    public void writeNativeBoolean(boolean value) { put((byte) (value ? 1 : 0)); }
    public void writeNativeByte(byte value) { put(value); }
    public void writeNativeShort(short value) { ensure(2); buffer.putShort(value); }
    public void writeNativeInt(int value) { ensure(4); buffer.putInt(value); }
    public void writeNativeLong(long value) { ensure(8); buffer.putLong(value); }
    public void writeNativeChar(char value) { ensure(2); buffer.putChar(value); }
    public void writeNativeFloat(float value) { ensure(4); buffer.putFloat(value); }
    public void writeNativeDouble(double value) { ensure(8); buffer.putDouble(value); }

    public void writeNativeString(String value) {
        if (value == null) { writeNativeInt(-1); return; }
        ensure(Math.addExact(4, Math.multiplyExact(value.length(), 2)));
        buffer.putInt(value.length());
        for (int index = 0; index < value.length(); index++) buffer.putChar(value.charAt(index));
    }

    public void writeNativeBinary(byte[] value) {
        if (value == null) { writeNativeInt(-1); return; }
        ensure(Math.addExact(4, value.length));
        buffer.putInt(value.length).put(value);
    }

    private static final int STRING_SCRATCH_INITIAL_BYTES = 512;
    private static final int STRING_SCRATCH_MAX_BYTES = 4096;

    private byte[] scratchForWrite(int needed) {
        byte[] scratch = stringScratch;
        int target = Math.min(STRING_SCRATCH_MAX_BYTES, Math.max(STRING_SCRATCH_INITIAL_BYTES, needed));
        if (scratch != null && scratch.length >= target) {
            return scratch;
        }
        int next = Math.min(STRING_SCRATCH_MAX_BYTES,
                Math.max(STRING_SCRATCH_INITIAL_BYTES, Integer.highestOneBit(Math.max(target - 1, 1)) << 1));
        scratch = new byte[next];
        stringScratch = scratch;
        return scratch;
    }

    private void writeStringChunk(String value, int start, int chars, boolean last) {
        if (chars == 0) {
            ensure(1);
            buffer.put((byte) 0);
            return;
        }
        int headerLen = (last && chars <= 31) ? 1 : (last && chars <= 1023) ? 2 : 3;
        // Reserve minimum bytes (header + 1 byte/char) up front: 0 slab growth for <= 16 KiB ASCII.
        ensure(headerLen + chars);
        byte[] scratch = scratchForWrite(headerLen + chars);
        int p = writeStringChunkHeader(scratch, chars, last);
        int end = start + chars;
        int cap = scratch.length;
        int index = start;
        while (index < end) {
            int runEnd = Math.min(end, index + (cap - p));
            while (index < runEnd) {
                char c = value.charAt(index);
                if (c >= 0x80) {
                    buffer.put(scratch, 0, p);
                    writeUtf8TailSlow(value, index, end, scratch);
                    return;
                }
                scratch[p++] = (byte) c;
                index++;
            }
            buffer.put(scratch, 0, p);
            p = 0;
        }
    }

    private static int writeStringChunkHeader(byte[] dst, int chars, boolean last) {
        if (last && chars <= 31) {
            dst[0] = (byte) chars;
            return 1;
        }
        if (last && chars <= 1023) {
            dst[0] = (byte) (0x30 + (chars >> 8));
            dst[1] = (byte) chars;
            return 2;
        }
        dst[0] = (byte) (last ? 'S' : 'R');
        dst[1] = (byte) (chars >> 8);
        dst[2] = (byte) chars;
        return 3;
    }

    private void writeUtf8TailSlow(String value, int start, int end, byte[] scratch) {
        int remainingUtf8 = 0;
        for (int i = start; i < end; i++) {
            char ch = value.charAt(i);
            remainingUtf8 += ch < 0x80 ? 1 : (ch < 0x800 ? 2 : 3);
        }
        ensure(remainingUtf8);
        int limit = scratch.length - 3;
        int p = 0;
        for (int index = start; index < end; index++) {
            char current = value.charAt(index);
            if (p > limit) {
                buffer.put(scratch, 0, p);
                p = 0;
            }
            if (current < 0x80) {
                scratch[p++] = (byte) current;
            } else if (current < 0x800) {
                scratch[p++] = (byte) (0xc0 | (current >> 6));
                scratch[p++] = (byte) (0x80 | (current & 0x3f));
            } else {
                scratch[p++] = (byte) (0xe0 | (current >> 12));
                scratch[p++] = (byte) (0x80 | ((current >> 6) & 0x3f));
                scratch[p++] = (byte) (0x80 | (current & 0x3f));
            }
        }
        if (p > 0) {
            buffer.put(scratch, 0, p);
        }
    }

    private static String truncate(String value, int maxChars) {
        if (value == null || value.length() <= maxChars) {
            return value;
        }
        int end = maxChars;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }

    private int findClass(String typeName, String[] fields) {
        for (int index = 0; index < classCount; index++) {
            if ((classTypes[index] == typeName && classFields[index] == fields)
                    || (classTypes[index].equals(typeName) && Arrays.equals(classFields[index], fields))) {
                return index;
            }
        }
        return -1;
    }

    private int addClass(String typeName, String[] fields) {
        if (classCount == classTypes.length) {
            classTypes = Arrays.copyOf(classTypes, classCount * 2);
            classFields = Arrays.copyOf(classFields, classCount * 2);
        }
        classTypes[classCount] = typeName;
        classFields[classCount] = fields;
        return classCount++;
    }

    private void put(byte value) {
        ensure(1);
        buffer.put(value);
    }

    private void ensure(int additionalBytes) {
        requireAttached();
        if (additionalBytes <= buffer.remaining()) {
            return;
        }
        int required = Math.addExact(buffer.position(), additionalBytes);
        int previousPosition = buffer.position();
        if (nativeHandle > 0) {
            buffer = NativeDubboBridge.growProviderResponse(nativeHandle, required)
                    .order(ByteOrder.BIG_ENDIAN);
            buffer.position(previousPosition);
            return;
        }
        int capacity = Math.max(required, Math.max(1024, buffer.capacity() * 2));
        ByteBuffer replacement = ByteBuffer.allocateDirect(capacity).order(ByteOrder.BIG_ENDIAN);
        ByteBuffer source = buffer.duplicate();
        source.flip();
        replacement.put(source);
        buffer = replacement;
    }

    private void requireAttached() {
        if (buffer == null) {
            throw new IllegalStateException("Hessian output is not attached");
        }
    }

    private void clearClassDefinitions() {
        if (classCount != 0) {
            clearClassDefinitionsSlow();
        }
    }

    private void clearClassDefinitionsSlow() {
        if (classTypes.length > 64) {
            classTypes = new String[8];
            classFields = new String[8][];
        } else {
            Arrays.fill(classTypes, 0, classCount, null);
            Arrays.fill(classFields, 0, classCount, null);
        }
        classCount = 0;
    }
}
