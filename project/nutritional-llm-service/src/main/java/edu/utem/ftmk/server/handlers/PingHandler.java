package edu.utem.ftmk.server.handlers;

import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;
import edu.utem.ftmk.server.RequestHandler;

/**
 * PingHandler responds to a "PING" action with "pong".
 *
 * This is the simplest possible handler and is useful for verifying that
 * the client-server TCP connection and JSON protocol are working correctly
 * before testing more complex handlers.
 *
 * Example request:  {"action":"PING","params":{}}
 * Example response: {"status":"OK","message":"pong","data":{}}
 */
public class PingHandler implements RequestHandler {

    @Override
    public Response handle(Request request) {
        return Response.ok("pong");
    }
}
