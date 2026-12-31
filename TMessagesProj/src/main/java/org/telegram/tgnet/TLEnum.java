package org.telegram.tgnet;

public interface TLEnum {
    String name();

    void serializeToStream(OutputSerializedData stream);

    default boolean is(TLObject response) {
        return response instanceof TLEnumObject && ((TLEnumObject<?>) response).value == this;
    }
}
