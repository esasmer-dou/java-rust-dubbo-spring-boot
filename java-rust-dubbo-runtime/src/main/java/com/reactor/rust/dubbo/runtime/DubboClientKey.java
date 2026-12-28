package com.reactor.rust.dubbo.runtime;

public record DubboClientKey(String interfaceName, String group, String version) {
    public DubboClientKey {
        interfaceName = requireText(interfaceName, "interfaceName");
        group = normalize(group);
        version = normalize(version);
    }

    public static DubboClientKey of(String interfaceName) {
        return new DubboClientKey(interfaceName, "", "");
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static String normalize(String value) {
        return value == null ? "" : value;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DubboClientKey that)) {
            return false;
        }
        return interfaceName.equals(that.interfaceName)
                && group.equals(that.group)
                && version.equals(that.version);
    }

    @Override
    public int hashCode() {
        int result = interfaceName.hashCode();
        result = 31 * result + group.hashCode();
        result = 31 * result + version.hashCode();
        return result;
    }

    @Override
    public String toString() {
        return "DubboClientKey[interfaceName=" + interfaceName
                + ", group=" + group + ", version=" + version + ']';
    }
}
