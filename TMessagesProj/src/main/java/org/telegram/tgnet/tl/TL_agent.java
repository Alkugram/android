package org.telegram.tgnet.tl;

import java.util.ArrayList;
import org.telegram.tgnet.InputSerializedData;
import org.telegram.tgnet.OutputSerializedData;
import org.telegram.tgnet.TLMethod;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;

/**
 * AlkuGram 13.2 beta port: restored from the official 13.2 beta APK (72549). Replace with the official 13.2 source once it is published.
 */
public class TL_agent {

    public static class Providers extends TLObject {
        public static Providers TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            return (Providers) TLObject.TLdeserialize(Providers.class, fromConstructor(constructor), stream, constructor, exception);
        }

        private static Providers fromConstructor(int constructor) {
            if (constructor == -2027776014) {
                return new TL_providers();
            }
            if (constructor != 1140283053) {
                return null;
            }
            return new TL_providersNotModified();
        }
    }

    public static class TL_providers extends Providers {
        public static final int constructor = -2027776014;
        public long hash;
        public ArrayList<agentProvider> providers = new ArrayList<>();

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            this.hash = stream.readInt64(exception);
            this.providers = Vector.deserialize(stream, agentProvider::TLdeserialize, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(this.hash);
            Vector.serialize(stream, this.providers);
        }
    }

    public static class agentProvider extends TLObject {
        public static final int constructor = 1194491015;
        public int flags;
        public long icon_emoji_id;

        public String id;
        public String key_url;
        public boolean models_searchable;
        public String title;
        public String vendor;

        public static agentProvider TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            return (agentProvider) TLObject.TLdeserialize(agentProvider.class, constructor == 1194491015 ? new agentProvider() : null, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            this.flags = stream.readInt32(exception);
            this.id = stream.readString(exception);
            this.title = stream.readString(exception);
            this.vendor = stream.readString(exception);
            this.key_url = stream.readString(exception);
            this.models_searchable = TLObject.hasFlag(this.flags, 1);
            if (TLObject.hasFlag(this.flags, 2)) {
                this.icon_emoji_id = stream.readInt64(exception);
            }
        }

        public void serializeParams(OutputSerializedData stream) {
            int flag = TLObject.setFlag(this.flags, 1, this.models_searchable);
            this.flags = flag;
            stream.writeInt32(flag);
            stream.writeString(this.id);
            stream.writeString(this.title);
            stream.writeString(this.vendor);
            stream.writeString(this.key_url);
            if (TLObject.hasFlag(this.flags, 2)) {
                stream.writeInt64(this.icon_emoji_id);
            }
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            serializeParams(stream);
        }
    }

    public static class connect extends TLMethod<settings> {
        public static final int constructor = -14388756;
        public String key;
        public String provider;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(this.provider);
            stream.writeString(this.key);
        }

        @Override
        public settings deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return settings.TLdeserialize(stream, constructor, exception);
        }
    }

    public static class disconnect extends TLMethod<settings> {
        public static final int constructor = -1698892007;
        public String provider;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(this.provider);
        }

        @Override
        public settings deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return settings.TLdeserialize(stream, constructor, exception);
        }
    }

    public static class getProviders extends TLMethod<Providers> {
        public static final int constructor = -837913581;
        public long hash;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeInt64(this.hash);
        }

        @Override
        public Providers deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return Providers.TLdeserialize(stream, constructor, exception);
        }
    }

    public static class getSettings extends TLMethod<settings> {
        public static final int constructor = -82864297;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }

        @Override
        public settings deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return settings.TLdeserialize(stream, constructor, exception);
        }
    }

    public static class providerKey extends TLObject {
        public static final int constructor = 2018344464;
        public int date_connected;
        public String key_last4;
        public String provider;

        public static providerKey TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            return (providerKey) TLObject.TLdeserialize(providerKey.class, constructor == 2018344464 ? new providerKey() : null, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            this.provider = stream.readString(exception);
            this.key_last4 = stream.readString(exception);
            this.date_connected = stream.readInt32(exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(this.provider);
            stream.writeString(this.key_last4);
            stream.writeInt32(this.date_connected);
        }
    }

    public static class setActiveProvider extends TLMethod<settings> {
        public static final int constructor = -1129164408;
        public String provider;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            stream.writeString(this.provider);
        }

        @Override
        public settings deserializeResponseT(InputSerializedData stream, int constructor, boolean exception) {
            return settings.TLdeserialize(stream, constructor, exception);
        }
    }

    public static class settings extends TLObject {
        public static final int constructor = -54304075;
        public String active_provider;
        public int flags;
        public ArrayList<providerKey> keys = new ArrayList<>();

        public static settings TLdeserialize(InputSerializedData stream, int constructor, boolean exception) {
            return (settings) TLObject.TLdeserialize(settings.class, constructor == -54304075 ? new settings() : null, stream, constructor, exception);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            this.flags = stream.readInt32(exception);
            this.keys = Vector.deserialize(stream, providerKey::TLdeserialize, exception);
            if (TLObject.hasFlag(this.flags, 1)) {
                this.active_provider = stream.readString(exception);
            }
        }

        public void serializeParams(OutputSerializedData stream) {
            int flag = TLObject.setFlag(this.flags, 1, this.active_provider != null);
            this.flags = flag;
            stream.writeInt32(flag);
            Vector.serialize(stream, this.keys);
            if (TLObject.hasFlag(this.flags, 1)) {
                stream.writeString(this.active_provider);
            }
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            serializeParams(stream);
        }
    }

    public static class updateAgentSettings extends TLRPC.Update {
        public static final int constructor = -1808471667;
        public settings settings;

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
            settings settingsVar = new settings();
            this.settings = settingsVar;
            settingsVar.readParams(stream, exception);
        }

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
            this.settings.serializeParams(stream);
        }
    }

    public static class TL_providersNotModified extends Providers {
        public static final int constructor = 1140283053;

        @Override
        public void serializeToStream(OutputSerializedData stream) {
            stream.writeInt32(constructor);
        }

        @Override
        public void readParams(InputSerializedData stream, boolean exception) {
        }
    }
}
