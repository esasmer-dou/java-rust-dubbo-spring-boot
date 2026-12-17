package com.reactor.rust.dubbo.runtime;

import java.math.BigDecimal;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Hessian2Input {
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
    private static final byte[] BIG_DECIMAL_DEF = Hessian2Output.encodeClassDefinition(BIG_DECIMAL, VALUE_FIELD);
    private static final byte[] LOCAL_DATE_DEF = Hessian2Output.encodeClassDefinition(LOCAL_DATE_HANDLE, DATE_FIELDS);
    private static final byte[] LOCAL_TIME_DEF = Hessian2Output.encodeClassDefinition(LOCAL_TIME_HANDLE, TIME_FIELDS);
    private static final byte[] LOCAL_DATE_TIME_DEF = Hessian2Output.encodeClassDefinition(LOCAL_DATE_TIME_HANDLE, DATE_TIME_FIELDS);
    private static final Object UNRESOLVED_REFERENCE = new Object();
    private static final String[] NO_CLASS_TYPES = new String[0];
    private static final String[][] NO_CLASS_FIELDS = new String[0][];
    private static final boolean[] NO_CLASS_CANONICAL = new boolean[0];
    private static final int STRING_SCRATCH_INITIAL_BYTES = 512;
    private static final int STRING_SCRATCH_MAX_BYTES = 4_096;

    private ByteBuffer buffer;
    // Direct JSON owns separate class tables; ordinary decoding creates these on demand.
    private String[] classTypes = NO_CLASS_TYPES;
    private String[][] classFields = NO_CLASS_FIELDS;
    private boolean[] classCanonical = NO_CLASS_CANONICAL;
    private String[] lastIncomingFields;
    private byte[] stringScratch;
    private int classCount;
    private List<String> types;
    private List<Object> references;
    // Direct JSON needs only the root; ordinary decoding allocates overflow slots on demand.
    private Object firstReference;
    private int referenceSize;
    private int streamingReferencePrefix = -1;
    private int discardedReferences;
    private boolean oversizedReferenceWindow;
    private int maxCollectionItems = 100_000;

    public void attach(ByteBuffer source, int length, int collectionLimit) {
        attach(source, length, collectionLimit, false);
    }

    void attachReadOnly(ByteBuffer source, int length, int collectionLimit) {
        attach(source, length, collectionLimit, true);
    }

    /**
     * Attaches directly to a thread-owned direct buffer without allocating a duplicate view.
     * Callers guarantee exclusive thread ownership of {@code source} until {@link #detach()}.
     */
    void attachDirect(ByteBuffer source, int length, int collectionLimit) {
        if (source == null || !source.isDirect()) {
            throw new IllegalArgumentException("Hessian input requires a direct ByteBuffer");
        }
        if (length < 0 || length > source.capacity()) {
            throw new IllegalArgumentException("Invalid Hessian input length " + length);
        }
        clearSessionState();
        if (source.order() != ByteOrder.BIG_ENDIAN) {
            source.order(ByteOrder.BIG_ENDIAN);
        }
        source.clear().limit(length);
        buffer = source;
        maxCollectionItems = collectionLimit;
    }

    private void attach(ByteBuffer source, int length, int collectionLimit, boolean readOnly) {
        if (source == null || !source.isDirect()) {
            throw new IllegalArgumentException("Hessian input requires a direct ByteBuffer");
        }
        if (length < 0 || length > source.capacity()) {
            throw new IllegalArgumentException("Invalid Hessian input length " + length);
        }
        clearSessionState();
        ByteBuffer view = readOnly ? source.asReadOnlyBuffer() : source.duplicate();
        if (view.order() != ByteOrder.BIG_ENDIAN) {
            view.order(ByteOrder.BIG_ENDIAN);
        }
        view.clear().limit(length);
        buffer = view;
        maxCollectionItems = collectionLimit;
    }

    public void detach() {
        buffer = null;
        clearSessionState();
    }

    public boolean readNull() {
        require(1);
        if (peek() == 'N') {
            buffer.get();
            return true;
        }
        return false;
    }

    public boolean readBoolean() {
        byte tag = get();
        if (tag == 'T') {
            return true;
        }
        if (tag == 'F') {
            return false;
        }
        throw unexpected("boolean", tag);
    }

    public int readInt() {
        return readIntTag(get());
    }

    public long readLong() {
        byte tag = get();
        if ((tag & 0xff) >= 0x80 && (tag & 0xff) <= 0xd7 || tag == 'I') {
            return readIntTag(tag);
        }
        int unsigned = tag & 0xff;
        if (unsigned >= 0xd8 && unsigned <= 0xef) {
            return unsigned - 0xe0;
        }
        if (unsigned >= 0xf0 && unsigned <= 0xff) {
            return ((unsigned - 0xf8) << 8) + unsigned(get());
        }
        if (unsigned >= 0x38 && unsigned <= 0x3f) {
            return ((unsigned - 0x3c) << 16) + (unsigned(get()) << 8) + unsigned(get());
        }
        if (tag == 0x59) {
            require(4);
            return buffer.getInt();
        }
        if (tag == 'L') {
            require(8);
            return buffer.getLong();
        }
        throw unexpected("long", tag);
    }

    public double readDouble() {
        byte tag = get();
        int unsigned = tag & 0xff;
        if (unsigned >= 0x80 && unsigned <= 0xd7 || tag == 'I') {
            return readIntTag(tag);
        }
        if (unsigned >= 0xd8 && unsigned <= 0xff || unsigned >= 0x38 && unsigned <= 0x3f
                || tag == 0x59 || tag == 'L') {
            buffer.position(buffer.position() - 1);
            return readLong();
        }
        return switch (tag) {
            case 0x5b -> 0.0d;
            case 0x5c -> 1.0d;
            case 0x5d -> get();
            case 0x5e -> { require(2); yield buffer.getShort(); }
            case 0x5f -> { require(4); yield 0.001d * buffer.getInt(); }
            case 'D' -> { require(8); yield buffer.getDouble(); }
            default -> throw unexpected("double", tag);
        };
    }

    public String readString() {
        if (readNull()) {
            return null;
        }
        return readStringTag(get());
    }

    public byte[] readBinary() {
        if (readNull()) {
            return null;
        }
        byte firstTag = get();
        if (isLastBinaryChunk(firstTag)) {
            int length = readBinaryChunkLength(buffer, firstTag);
            require(length);
            byte[] output = new byte[length];
            buffer.get(output, 0, length);
            return output;
        }
        buffer.position(buffer.position() - 1);
        ByteBuffer scan = buffer.duplicate();
        int total = scanBinaryLength(scan);
        byte[] output = new byte[total];
        int offset = 0;
        while (true) {
            byte tag = get();
            int length = readBinaryChunkLength(buffer, tag);
            require(length);
            buffer.get(output, offset, length);
            offset += length;
            if (isLastBinaryChunk(tag)) {
                return output;
            }
        }
    }

    private int scanBinaryLength(ByteBuffer source) {
        int total = 0;
        while (true) {
            require(source, 1);
            byte tag = source.get();
            int length = readBinaryChunkLength(source, tag);
            require(source, length);
            source.position(source.position() + length);
            total = Math.addExact(total, length);
            if (isLastBinaryChunk(tag)) {
                return total;
            }
        }
    }

    private static int readBinaryChunkLength(ByteBuffer source, byte tag) {
        int unsigned = tag & 0xff;
        if (unsigned >= 0x20 && unsigned <= 0x2f) {
            return unsigned - 0x20;
        }
        if (unsigned >= 0x34 && unsigned <= 0x37) {
            require(source, 1);
            return ((unsigned - 0x34) << 8) + unsigned(source.get());
        }
        if (tag == 'A' || tag == 'B') {
            require(source, 2);
            return Short.toUnsignedInt(source.getShort());
        }
        throw unexpected("binary", tag);
    }

    private static boolean isLastBinaryChunk(byte tag) {
        int unsigned = tag & 0xff;
        return unsigned >= 0x20 && unsigned <= 0x2f
                || unsigned >= 0x34 && unsigned <= 0x37
                || tag == 'B';
    }

    public int readListStart() {
        byte tag = get();
        int unsigned = tag & 0xff;
        int length;
        if (unsigned >= 0x78 && unsigned <= 0x7f) {
            length = unsigned - 0x78;
        } else if (unsigned >= 0x70 && unsigned <= 0x77) {
            readType();
            length = unsigned - 0x70;
        } else if (tag == 'X') {
            length = readInt();
        } else if (tag == 'V') {
            readType();
            length = readInt();
        } else if (tag == 'U') {
            readType();
            length = -1;
        } else if (tag == 'W') {
            length = -1;
        } else {
            throw unexpected("list", tag);
        }
        if (length < -1 || length > maxCollectionItems) {
            throw new DubboCodecException("Hessian list length exceeds configured limit: " + length);
        }
        reserveReference();
        return length;
    }

    public boolean hasMoreListEntries(int declaredSize, int decodedItems) {
        if (decodedItems < 0 || decodedItems > maxCollectionItems) {
            throw new DubboCodecException("Hessian list item count exceeds configured limit");
        }
        return declaredSize >= 0 ? decodedItems < declaredSize : peek() != 'Z';
    }

    public void readListEnd(int declaredSize) {
        if (declaredSize < 0) {
            byte tag = get();
            if (tag != 'Z') {
                throw unexpected("list end", tag);
            }
        }
    }

    public void readMapStart() {
        byte tag = get();
        if (tag == 'H') {
            reserveReference();
            return;
        }
        if (tag == 'M') {
            readType();
            reserveReference();
            return;
        }
        throw unexpected("map", tag);
    }

    public boolean hasMoreMapEntries() {
        return peek() != 'Z';
    }

    public void readMapEnd() {
        byte tag = get();
        if (tag != 'Z') {
            throw unexpected("map end", tag);
        }
    }

    public void expectObject(String expectedType, String[] expectedFields) {
        String[] actualFields = readObjectFields(expectedType);
        if (!Arrays.equals(actualFields, expectedFields)) {
            throw new DubboCodecException("Hessian object schema mismatch. Expected " + expectedType
                    + Arrays.toString(expectedFields) + " but received "
                    + Arrays.toString(actualFields));
        }
    }

    public String[] readObjectFields(String expectedType) {
        int classRef = readObjectClassRef();
        String actualType = classTypes[classRef];
        if (!actualType.equals(expectedType)) {
            throw new DubboCodecException("Hessian object type mismatch. Expected " + expectedType
                    + " but received " + actualType);
        }
        reserveReference();
        return classFields[classRef];
    }

    /**
     * Fast-path object header reader for generated DTO codecs. Matches canonical Hessian2 {@code 'C'}
     * class-definition bytes directly in the direct buffer without allocating type/field Strings.
     * Returns {@code true} when the incoming object fields match {@code expectedFields} positionally;
     * returns {@code false} (storing incoming fields in {@link #lastObjectFields()}) when schema drift
     * or non-canonical encoding requires the field-name dispatch fallback.
     */
    public boolean readCanonicalObject(String expectedType, byte[] canonicalDef, String[] expectedFields) {
        byte tag = peek();
        if (tag == 'C') {
            int pos = buffer.position();
            if (buffer.remaining() >= canonicalDef.length && matchesCanonicalDef(pos, canonicalDef)) {
                buffer.position(pos + canonicalDef.length);
                appendClassDefinition(expectedType, expectedFields, true);
            } else {
                buffer.get();
                readClassDefinition();
            }
            tag = get();
        } else {
            buffer.get();
        }
        int classRef = decodeObjectClassRef(tag);
        if (classCanonical[classRef] && classTypes[classRef] == expectedType) {
            reserveReference();
            return true;
        }
        String actualType = classTypes[classRef];
        if (!actualType.equals(expectedType)) {
            throw new DubboCodecException("Hessian object type mismatch. Expected " + expectedType
                    + " but received " + actualType);
        }
        reserveReference();
        lastIncomingFields = classFields[classRef];
        return false;
    }

    public String[] lastObjectFields() {
        return lastIncomingFields;
    }

    private boolean matchesCanonicalDef(int pos, byte[] canonicalDef) {
        int len = canonicalDef.length;
        if (len == 0) {
            return true;
        }
        if (buffer.get(pos) != canonicalDef[0] || buffer.get(pos + len - 1) != canonicalDef[len - 1]) {
            return false;
        }
        if (len <= STRING_SCRATCH_MAX_BYTES) {
            byte[] scratch = scratchForString(len);
            buffer.get(pos, scratch, 0, len);
            return Arrays.equals(scratch, 0, len, canonicalDef, 0, len);
        }
        for (int i = 1; i < len - 1; i++) {
            if (buffer.get(pos + i) != canonicalDef[i]) {
                return false;
            }
        }
        return true;
    }

    private int readObjectClassRef() {
        byte tag = get();
        if (tag == 'C') {
            readClassDefinition();
            tag = get();
        }
        return decodeObjectClassRef(tag);
    }

    private int decodeObjectClassRef(byte tag) {
        int classRef;
        int unsigned = tag & 0xff;
        if (unsigned >= 0x60 && unsigned <= 0x6f) {
            classRef = unsigned - 0x60;
        } else if (tag == 'O') {
            classRef = readInt();
        } else {
            throw unexpected("object", tag);
        }
        if (classRef < 0 || classRef >= classCount) {
            throw new DubboCodecException("Unknown Hessian class reference " + classRef);
        }
        return classRef;
    }

    private ObjectDescriptor readObjectDescriptor() {
        int classRef = readObjectClassRef();
        return new ObjectDescriptor(classTypes[classRef], classFields[classRef]);
    }

    public BigDecimal readBigDecimal() {
        if (readNull()) {
            return null;
        }
        if (isReference()) return (BigDecimal) readReference();
        int reference = referenceCount();
        if (!readCanonicalObject(BIG_DECIMAL, BIG_DECIMAL_DEF, VALUE_FIELD)) {
            if (!Arrays.equals(lastIncomingFields, VALUE_FIELD)) {
                throw new DubboCodecException("Hessian object schema mismatch. Expected " + BIG_DECIMAL
                        + Arrays.toString(VALUE_FIELD) + " but received "
                        + Arrays.toString(lastIncomingFields));
            }
        }
        return completeReference(reference, new BigDecimal(readString()));
    }

    public Date readDate() {
        if (readNull()) {
            return null;
        }
        byte tag = get();
        if (tag == 'J') {
            require(8);
            return new Date(buffer.getLong());
        }
        if (tag == 'K') {
            require(4);
            return new Date(buffer.getInt() * 60_000L);
        }
        throw unexpected("date", tag);
    }

    public LocalDate readLocalDate() {
        if (readNull()) {
            return null;
        }
        if (isReference()) return (LocalDate) readReference();
        int reference = referenceCount();
        if (readCanonicalObject(LOCAL_DATE_HANDLE, LOCAL_DATE_DEF, DATE_FIELDS)) {
            int year = readInt();
            int month = readInt();
            int day = readInt();
            return completeReference(reference, LocalDate.of(year, month, day));
        }
        String[] fields = lastIncomingFields;
        int year = 0;
        int month = 0;
        int day = 0;
        for (String field : fields) {
            switch (field) {
                case "year" -> year = readInt();
                case "month" -> month = readInt();
                case "day" -> day = readInt();
                default -> skipValue();
            }
        }
        return completeReference(reference, LocalDate.of(year, month, day));
    }

    public LocalTime readLocalTime() {
        if (readNull()) {
            return null;
        }
        if (isReference()) return (LocalTime) readReference();
        int reference = referenceCount();
        if (readCanonicalObject(LOCAL_TIME_HANDLE, LOCAL_TIME_DEF, TIME_FIELDS)) {
            int hour = readInt();
            int minute = readInt();
            int second = readInt();
            int nano = readInt();
            return completeReference(reference, LocalTime.of(hour, minute, second, nano));
        }
        String[] fields = lastIncomingFields;
        int hour = 0;
        int minute = 0;
        int second = 0;
        int nano = 0;
        for (String field : fields) {
            switch (field) {
                case "hour" -> hour = readInt();
                case "minute" -> minute = readInt();
                case "second" -> second = readInt();
                case "nano" -> nano = readInt();
                default -> skipValue();
            }
        }
        return completeReference(reference, LocalTime.of(hour, minute, second, nano));
    }

    public LocalDateTime readLocalDateTime() {
        if (readNull()) {
            return null;
        }
        if (isReference()) return (LocalDateTime) readReference();
        int reference = referenceCount();
        if (readCanonicalObject(LOCAL_DATE_TIME_HANDLE, LOCAL_DATE_TIME_DEF, DATE_TIME_FIELDS)) {
            LocalDate date = readLocalDate();
            LocalTime time = readLocalTime();
            if (date == null || time == null) {
                throw new DubboCodecException("Incomplete Hessian LocalDateTime handle");
            }
            return completeReference(reference, LocalDateTime.of(date, time));
        }
        String[] fields = lastIncomingFields;
        LocalDate date = null;
        LocalTime time = null;
        for (String field : fields) {
            switch (field) {
                case "date" -> date = readLocalDate();
                case "time" -> time = readLocalTime();
                default -> skipValue();
            }
        }
        if (date == null || time == null) {
            throw new DubboCodecException("Incomplete Hessian LocalDateTime handle");
        }
        return completeReference(reference, LocalDateTime.of(date, time));
    }

    public Object readDynamic() {
        byte tag = peek();
        int unsigned = tag & 0xff;
        if (tag == 'N') {
            buffer.get();
            return null;
        }
        if (tag == 'Q') {
            return readReference();
        }
        if (tag == 'T' || tag == 'F') {
            return readBoolean();
        }
        if (unsigned >= 0x80 && unsigned <= 0xd7 || tag == 'I') {
            return readInt();
        }
        if (unsigned >= 0xd8 && unsigned <= 0xff || unsigned >= 0x38 && unsigned <= 0x3f
                || tag == 0x59 || tag == 'L') {
            return readLong();
        }
        if (tag == 0x5b || tag == 0x5c || tag == 0x5d || tag == 0x5e || tag == 0x5f
                || tag == 'D') {
            return readDouble();
        }
        if (unsigned <= 0x1f || unsigned >= 0x30 && unsigned <= 0x33
                || tag == 'R' || tag == 'S') {
            return readString();
        }
        if (unsigned >= 0x20 && unsigned <= 0x2f || unsigned >= 0x34 && unsigned <= 0x37
                || tag == 'A' || tag == 'B') {
            return readBinary();
        }
        if (unsigned >= 0x70 && unsigned <= 0x7f || tag == 'U' || tag == 'V'
                || tag == 'W' || tag == 'X') {
            int reference = referenceCount();
            int size = readListStart();
            List<Object> values = new ArrayList<>(Math.max(size, 0));
            completeReference(reference, values);
            int index = 0;
            while (hasMoreListEntries(size, index)) {
                values.add(readDynamic());
                index++;
            }
            readListEnd(size);
            return values;
        }
        if (tag == 'H' || tag == 'M') {
            int reference = referenceCount();
            readMapStart();
            Map<Object, Object> values = new LinkedHashMap<>();
            completeReference(reference, values);
            while (hasMoreMapEntries()) {
                values.put(readDynamic(), readDynamic());
            }
            readMapEnd();
            return values;
        }
        if (tag == 'J' || tag == 'K') {
            return readDate();
        }
        if (tag == 'C' || unsigned >= 0x60 && unsigned <= 0x6f || tag == 'O') {
            ObjectDescriptor descriptor = readObjectDescriptor();
            int reference = reserveReference();
            if (descriptor.typeName().equals(BIG_DECIMAL)
                    && Arrays.equals(descriptor.fields(), VALUE_FIELD)) {
                return completeReference(reference, new BigDecimal(readString()));
            }
            if (descriptor.typeName().equals(LOCAL_DATE_HANDLE)
                    && sameFields(descriptor.fields(), DATE_FIELDS)) {
                int year = 0;
                int month = 0;
                int day = 0;
                for (String field : descriptor.fields()) {
                    switch (field) {
                        case "year" -> year = readInt();
                        case "month" -> month = readInt();
                        case "day" -> day = readInt();
                        default -> skipValue();
                    }
                }
                return completeReference(reference, LocalDate.of(year, month, day));
            }
            if (descriptor.typeName().equals(LOCAL_TIME_HANDLE)
                    && sameFields(descriptor.fields(), TIME_FIELDS)) {
                int hour = 0;
                int minute = 0;
                int second = 0;
                int nano = 0;
                for (String field : descriptor.fields()) {
                    switch (field) {
                        case "hour" -> hour = readInt();
                        case "minute" -> minute = readInt();
                        case "second" -> second = readInt();
                        case "nano" -> nano = readInt();
                        default -> skipValue();
                    }
                }
                return completeReference(reference, LocalTime.of(hour, minute, second, nano));
            }
            if (descriptor.typeName().equals(LOCAL_DATE_TIME_HANDLE)
                    && sameFields(descriptor.fields(), DATE_TIME_FIELDS)) {
                LocalDate date = null;
                LocalTime time = null;
                for (String field : descriptor.fields()) {
                    switch (field) {
                        case "date" -> date = (LocalDate) readDynamic();
                        case "time" -> time = (LocalTime) readDynamic();
                        default -> skipValue();
                    }
                }
                if (date == null || time == null) {
                    throw new DubboCodecException("Incomplete Hessian LocalDateTime handle");
                }
                return completeReference(reference, LocalDateTime.of(date, time));
            }
            Map<String, Object> fields = new LinkedHashMap<>();
            DynamicDubboObject value = new DynamicDubboObject(descriptor.typeName(), fields);
            completeReference(reference, value);
            for (String field : descriptor.fields()) {
                fields.put(field, readDynamic());
            }
            return value;
        }
        throw unexpected("dynamic value", tag);
    }

    public void skipValue() {
        readDynamic();
    }

    private int reserveReference() {
        int index = referenceCount();
        if (referenceSize == 0) {
            firstReference = UNRESOLVED_REFERENCE;
        } else {
            if (references == null) references = new ArrayList<>(16);
            references.add(UNRESOLVED_REFERENCE);
        }
        referenceSize++;
        return index;
    }

    /** Index of the next reference-bearing value, before reading its header. */
    public int referenceCount() {
        return referenceSize + discardedReferences;
    }

    void beginStreamingReferenceWindow() {
        streamingReferencePrefix = referenceSize;
    }

    void discardConsumedStreamingReferences() {
        if (streamingReferencePrefix < 0) return;
        int size = referenceSize;
        int consumed = size - streamingReferencePrefix;
        if (consumed == 0) return;
        oversizedReferenceWindow |= size > 1_024;
        for (int index = size - 1; index >= streamingReferencePrefix; index--) {
            if (index == 0) firstReference = null;
            else references.remove(index - 1);
        }
        referenceSize = streamingReferencePrefix;
        discardedReferences += consumed;
    }

    int retainedReferenceCount() { return referenceSize; }

    private int referenceOffset(int index) {
        if (streamingReferencePrefix >= 0 && index >= streamingReferencePrefix) {
            if (index < streamingReferencePrefix + discardedReferences) {
                throw new DubboCodecException("One-pass streaming cannot resolve a Hessian reference "
                        + "to a previous item; use regular List operations before streamingIterator() "
                        + "to materialize a result with cross-item references");
            }
            return index - discardedReferences;
        }
        return index;
    }

    public boolean isReference() {
        return peek() == 'Q';
    }

    public Object readReference() {
        byte tag = get();
        if (tag != 'Q') throw unexpected("reference", tag);
        int index = readInt();
        index = referenceOffset(index);
        if (index < 0 || index >= referenceSize) {
            throw new DubboCodecException("Invalid Hessian object reference " + index);
        }
        Object value = index == 0 ? firstReference : references.get(index - 1);
        if (value == UNRESOLVED_REFERENCE) {
            throw new DubboCodecException("Unresolved Hessian reference " + index
                    + "; a cyclic immutable value cannot be decoded before construction");
        }
        return value;
    }

    public <T> T completeReference(int index, T value) {
        index = referenceOffset(index);
        if (index < 0 || index >= referenceSize) {
            throw new DubboCodecException("Invalid Hessian reference slot " + index);
        }
        if (index == 0) firstReference = value;
        else references.set(index - 1, value);
        return value;
    }

    private static boolean sameFields(String[] actual, String[] expected) {
        if (actual.length != expected.length) {
            return false;
        }
        for (String field : expected) {
            boolean found = false;
            for (String current : actual) {
                if (field.equals(current)) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    public int remaining() {
        if (buffer == null) {
            throw new IllegalStateException("Hessian input is not attached");
        }
        return buffer.remaining();
    }

    private void clearSessionState() {
        if (classCount != 0 || types != null || referenceSize != 0 || streamingReferencePrefix >= 0) {
            clearSessionStateSlow();
        }
    }

    private void clearSessionStateSlow() {
        if (classCount != 0) {
            if (classTypes.length > 64) {
                classTypes = NO_CLASS_TYPES;
                classFields = NO_CLASS_FIELDS;
                classCanonical = NO_CLASS_CANONICAL;
            } else {
                Arrays.fill(classTypes, 0, classCount, null);
                Arrays.fill(classFields, 0, classCount, null);
                Arrays.fill(classCanonical, 0, classCount, false);
            }
            classCount = 0;
        }
        lastIncomingFields = null;

        if (types != null) {
            if (types.size() > 64) types = null;
            else if (!types.isEmpty()) types.clear();
        }

        if (referenceSize != 0 || streamingReferencePrefix >= 0) {
            if (references != null) {
                if (referenceSize > 1_024 || oversizedReferenceWindow) references = null;
                else references.clear();
            }
            firstReference = null;
            referenceSize = 0;
            streamingReferencePrefix = -1;
            discardedReferences = 0;
            oversizedReferenceWindow = false;
        }
    }

    private int readIntTag(byte tag) {
        int unsigned = tag & 0xff;
        if (unsigned >= 0x80 && unsigned <= 0xbf) {
            return unsigned - 0x90;
        }
        if (unsigned >= 0xc0 && unsigned <= 0xcf) {
            return ((unsigned - 0xc8) << 8) + unsigned(get());
        }
        if (unsigned >= 0xd0 && unsigned <= 0xd7) {
            return ((unsigned - 0xd4) << 16) + (unsigned(get()) << 8) + unsigned(get());
        }
        if (tag == 'I') {
            require(4);
            return buffer.getInt();
        }
        throw unexpected("int", tag);
    }

    private String readStringTag(byte firstTag) {
        int unsigned = firstTag & 0xff;
        int chars;
        boolean last;
        if (unsigned <= 0x1f) {
            chars = unsigned;
            last = true;
        } else if (unsigned >= 0x30 && unsigned <= 0x33) {
            chars = ((unsigned - 0x30) << 8) + unsigned(get());
            last = true;
        } else if (firstTag == 'R' || firstTag == 'S') {
            require(2);
            chars = Short.toUnsignedInt(buffer.getShort());
            last = firstTag == 'S';
        } else {
            throw unexpected("string", firstTag);
        }

        if (last) {
            if (chars == 0) {
                return "";
            }
            // Fast path for single-chunk ASCII strings: 1 bounds check + 1 bulk read -> Compact String.
            require(chars);
            int pos = buffer.position();
            byte[] ascii = scratchForString(chars);
            buffer.get(pos, ascii, 0, chars);
            int or = 0;
            for (int i = 0; i < chars; i++) {
                or |= ascii[i];
            }
            if ((or & 0x80) == 0) {
                buffer.position(pos + chars);
                return decodeAsciiString(ascii, chars);
            }
            return readNonAsciiStringSlow(ascii, pos, chars);
        }
        return readMultiChunkStringSlow(chars);
    }

    private byte[] scratchForString(int chars) {
        if (chars > STRING_SCRATCH_MAX_BYTES) {
            return new byte[chars];
        }
        byte[] scratch = stringScratch;
        if (scratch != null && scratch.length >= chars) {
            return scratch;
        }
        int next = Math.max(STRING_SCRATCH_INITIAL_BYTES,
                Math.min(STRING_SCRATCH_MAX_BYTES, Integer.highestOneBit(Math.max(chars - 1, 1)) << 1));
        scratch = new byte[next];
        stringScratch = scratch;
        return scratch;
    }

    private static final class CharScratchHolder {
        private static final int MAX_RETAINED_CHARS = 1_024;
        private static final ThreadLocal<char[]> SCRATCH = new ThreadLocal<>();

        private static char[] borrow(int chars) {
            if (chars > MAX_RETAINED_CHARS) {
                return new char[chars];
            }
            char[] scratch = SCRATCH.get();
            if (scratch != null && scratch.length >= chars) {
                return scratch;
            }
            int next = Math.max(128,
                    Math.min(MAX_RETAINED_CHARS, Integer.highestOneBit(Math.max(chars - 1, 1)) << 1));
            scratch = new char[next];
            SCRATCH.set(scratch);
            return scratch;
        }
    }

    private String readNonAsciiStringSlow(byte[] ascii, int pos, int chars) {
        char[] out = CharScratchHolder.borrow(chars);
        int prefix = 0;
        while (prefix < chars && (ascii[prefix] & 0x80) == 0) {
            out[prefix] = (char) ascii[prefix];
            prefix++;
        }
        buffer.position(pos + prefix);
        int idx = prefix;
        while (idx < chars) {
            int current = unsigned(get());
            if (current < 0x80) {
                out[idx++] = (char) current;
            } else if ((current & 0xe0) == 0xc0) {
                out[idx++] = (char) ((current & 0x1f) << 6 | unsigned(get()) & 0x3f);
            } else if ((current & 0xf0) == 0xe0) {
                out[idx++] = (char) ((current & 0x0f) << 12
                        | (unsigned(get()) & 0x3f) << 6 | unsigned(get()) & 0x3f);
            } else {
                throw new DubboCodecException("Unsupported Hessian UTF-8 sequence");
            }
        }
        return new String(out, 0, chars);
    }

    private String readMultiChunkStringSlow(int chars) {
        StringBuilder output = new StringBuilder(Math.max(16, chars));
        appendUtf8Chars(output, chars);
        while (true) {
            byte tag = get();
            int chunkUnsigned = tag & 0xff;
            int chunkChars;
            boolean chunkLast;
            if (chunkUnsigned <= 0x1f) {
                chunkChars = chunkUnsigned;
                chunkLast = true;
            } else if (chunkUnsigned >= 0x30 && chunkUnsigned <= 0x33) {
                chunkChars = ((chunkUnsigned - 0x30) << 8) + unsigned(get());
                chunkLast = true;
            } else if (tag == 'R' || tag == 'S') {
                require(2);
                chunkChars = Short.toUnsignedInt(buffer.getShort());
                chunkLast = tag == 'S';
            } else {
                throw unexpected("string", tag);
            }
            appendUtf8Chars(output, chunkChars);
            if (chunkLast) {
                return output.toString();
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static String decodeAsciiString(byte[] ascii, int length) {
        return new String(ascii, 0, 0, length);
    }

    private void appendUtf8Chars(StringBuilder output, int chars) {
        for (int index = 0; index < chars; index++) {
            int current = unsigned(get());
            if (current < 0x80) {
                output.append((char) current);
            } else if ((current & 0xe0) == 0xc0) {
                output.append((char) ((current & 0x1f) << 6 | unsigned(get()) & 0x3f));
            } else if ((current & 0xf0) == 0xe0) {
                output.append((char) ((current & 0x0f) << 12
                        | (unsigned(get()) & 0x3f) << 6 | unsigned(get()) & 0x3f));
            } else {
                throw new DubboCodecException("Unsupported Hessian UTF-8 sequence");
            }
        }
    }

    private void readClassDefinition() {
        String type = readString();
        int fieldCount = readInt();
        if (fieldCount < 0 || fieldCount > maxCollectionItems) {
            throw new DubboCodecException("Invalid Hessian class field count " + fieldCount);
        }
        String[] fields = new String[fieldCount];
        for (int index = 0; index < fieldCount; index++) {
            fields[index] = readString();
        }
        appendClassDefinition(type, fields, false);
    }

    private void appendClassDefinition(String type, String[] fields, boolean canonical) {
        if (classTypes.length == 0) {
            classTypes = new String[8];
            classFields = new String[8][];
            classCanonical = new boolean[8];
        } else if (classCount == classTypes.length) {
            classTypes = Arrays.copyOf(classTypes, classCount * 2);
            classFields = Arrays.copyOf(classFields, classCount * 2);
            classCanonical = Arrays.copyOf(classCanonical, classCount * 2);
        }
        classTypes[classCount] = type;
        classFields[classCount] = fields;
        classCanonical[classCount] = canonical;
        classCount++;
    }

    private void readType() {
        byte tag = peek();
        int unsigned = tag & 0xff;
        if (unsigned <= 0x1f || unsigned >= 0x30 && unsigned <= 0x33
                || tag == 'R' || tag == 'S') {
            registerType(readString());
            return;
        }
        int index = readInt();
        if (types == null || index < 0 || index >= types.size()) {
            throw new DubboCodecException("Invalid Hessian type reference " + index);
        }
    }

    private byte peek() {
        require(1);
        return buffer.get(buffer.position());
    }

    private byte get() {
        require(1);
        return buffer.get();
    }

    private void require(int bytes) {
        if (buffer == null || bytes < 0 || buffer.remaining() < bytes) {
            throw new DubboCodecException("Incomplete Hessian payload");
        }
    }

    private static void require(ByteBuffer source, int bytes) {
        if (bytes < 0 || source.remaining() < bytes) {
            throw new DubboCodecException("Incomplete Hessian payload");
        }
    }

    private static int unsigned(byte value) {
        return value & 0xff;
    }

    private static DubboCodecException unexpected(String expected, byte actual) {
        return new DubboCodecException(
                "Expected Hessian " + expected + " but got tag 0x" + Integer.toHexString(actual & 0xff));
    }

    private record ObjectDescriptor(String typeName, String[] fields) {
    }

    /** Opt-in adapter; all cursor state belongs to a bounded pooled direct context. */
    public int transcodeStringToUtf8Json(byte[] out, int outPos, OutputStream flushTarget) throws IOException {
        return Hessian2JsonTranscoder.transcodeString(this, out, outPos, flushTarget);
    }

    ByteBuffer jsonBuffer() {
        if (buffer == null) throw new IllegalStateException("Hessian input is not attached");
        return buffer;
    }

    int jsonCollectionLimit() { return maxCollectionItems; }

    void jsonListRoot(String typeName) {
        if (typeName != null) registerType(typeName);
        reserveReference();
    }

    private void registerType(String typeName) {
        if (types == null) types = new ArrayList<>(4);
        types.add(typeName);
    }

    /** Hessian encodes a Java char as one UTF-16 string unit, not an integer. */
    public char readChar() {
        int tag = unsigned(peek());
        if (!(tag <= 0x1f || tag >= 0x30 && tag <= 0x33 || tag == 'R' || tag == 'S')) {
            int value = readInt(); // Accept frames written by the earlier generated provider.
            if (value < Character.MIN_VALUE || value > Character.MAX_VALUE) {
                throw new DubboCodecException("Integer outside declared char range");
            }
            return (char) value;
        }
        int value = -1;
        while (true) {
            tag = unsigned(get());
            int length;
            boolean last;
            if (tag <= 0x1f) {
                length = tag;
                last = true;
            } else if (tag >= 0x30 && tag <= 0x33) {
                length = ((tag - 0x30) << 8) + unsigned(get());
                last = true;
            } else if (tag == 'R' || tag == 'S') {
                require(2);
                length = Short.toUnsignedInt(buffer.getShort());
                last = tag == 'S';
            } else {
                throw unexpected("char string", (byte) tag);
            }
            if (length > 1 || length == 1 && value >= 0) {
                throw new DubboCodecException("Hessian char requires exactly one UTF-16 unit");
            }
            if (length == 1) {
                int first = unsigned(get());
                if (first < 0x80) {
                    value = first;
                } else if (first >= 0xc2 && first <= 0xdf) {
                    value = ((first & 0x1f) << 6) | readCharContinuation();
                } else if (first >= 0xe0 && first <= 0xef) {
                    value = ((first & 0x0f) << 12) | (readCharContinuation() << 6)
                            | readCharContinuation();
                    if (value < 0x800) throw new DubboCodecException("Overlong Hessian char encoding");
                } else {
                    throw new DubboCodecException("Invalid Hessian char encoding");
                }
            }
            if (last) {
                if (value < 0) throw new DubboCodecException("Hessian char string must not be empty");
                return (char) value;
            }
        }
    }

    private int readCharContinuation() {
        int next = unsigned(get());
        if ((next & 0xc0) != 0x80) throw new DubboCodecException("Invalid Hessian char continuation");
        return next & 0x3f;
    }

    public boolean hasMoreBoundedMapEntries(int decodedEntries) {
        if (decodedEntries < 0) throw new DubboCodecException("Invalid Hessian map entry count");
        boolean more = hasMoreMapEntries();
        if (more && decodedEntries >= maxCollectionItems) {
            throw new DubboCodecException("Hessian map entry count exceeds configured limit");
        }
        return more;
    }
}
