package io.quarkiverse.mutationtesting.test.discovery;

import io.quarkus.security.Authenticated;
import io.quarkus.websockets.next.OnTextMessage;
import io.quarkus.websockets.next.WebSocket;

/**
 * An endpoint whose security annotation only decides whether a connection is opened.
 */
@WebSocket(path = "/secured")
@Authenticated
public class SecuredEndpoint {

    @OnTextMessage
    String echo(String message) {
        return message;
    }

    /**
     * WebSockets Next keeps the check of this one by the id and not by the name of the class.
     */
    @WebSocket(path = "/secured-with-an-id", endpointId = "tickets")
    @Authenticated
    public static class WithAnId {

        @OnTextMessage
        String echo(String message) {
            return message;
        }
    }
}
