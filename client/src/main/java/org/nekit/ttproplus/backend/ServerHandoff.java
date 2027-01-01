package org.nekit.ttproplus.backend;

// Both activities run on the main looper. The list may resume before or after
// the previous screen stops, so keep a single request until its listener is ready.
public final class ServerHandoff {
    public final String target;
    public final boolean connected;

    public ServerHandoff(String target, boolean connected) {
        this.target = target;
        this.connected = connected;
    }

    public static final class Queue {
        private Runnable listener;
        private ServerHandoff pending;

        public void observe(Runnable listener) {
            this.listener = listener;
            changed();
        }

        public void remove(Runnable listener) {
            if (this.listener == listener) this.listener = null;
        }

        public void ready(ServerHandoff request) {
            pending = request;
            changed();
        }

        public void changed() {
            if (listener != null) listener.run();
        }

        public ServerHandoff take() {
            ServerHandoff result = pending;
            pending = null;
            return result;
        }
    }
}
