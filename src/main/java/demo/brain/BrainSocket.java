package demo.brain;

import io.quarkus.websockets.next.CloseReason;
import io.quarkus.websockets.next.OnClose;
import io.quarkus.websockets.next.OnOpen;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;
import io.quarkus.websockets.next.WebSocketConnection;
import io.vertx.core.buffer.Buffer;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import tools.jackson.databind.ObjectMapper;

/** The page asks for one picture after the other, and says each time what the fly feels. The newest page gets the brain. */
@Singleton
@WebSocket(path = "/brain")
public class BrainSocket {

    private static final int MOVED = 4000; // tells the older page not to come back by itself

    /** @param ready false while the brain is loaded */
    public record News(boolean ready, int neurons, int connections, String doing, String problem, Brain.State state) {
    }

    @Inject
    Brain brain;
    @Inject
    ObjectMapper json;

    private volatile WebSocketConnection page;

    @OnOpen
    void open(WebSocketConnection next) {
        var before = page;
        page = next;
        if (before != null && before.isOpen()) {
            before.close(new CloseReason(MOVED, "moved")).subscribe().with(done -> { }, failed -> { });
        }
    }

    @OnClose
    void close(WebSocketConnection gone) {
        if (page == gone) {
            page = null;
        }
    }

    @OnTextMessage
    void look(String text, WebSocketConnection from) throws Exception {
        var look = json.readValue(text, Brain.Look.class);
        var frame = brain.ready() ? brain.frame(look) : null;
        from.sendTextAndAwait(json.writeValueAsString(new News(brain.ready(), brain.neurons(), brain.connections(), brain.doing(), brain.problem(), frame == null ? null : frame.state())));
        if (frame != null) {
            show(from, Buffer.buffer(frame.picture()));
        }
    }

    private static void show(WebSocketConnection to, Buffer picture) {
        try {
            to.sendBinaryAndAwait(picture);
        } catch (RuntimeException e) { // the page left just now
        }
    }
}
