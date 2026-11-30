package edu.utem.ftmk.server;

import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;

/**
 * RequestHandler is the abstraction that every server-side action must
 * implement.
 *
 * Each concrete handler (e.g. PingHandler, RunLlmPromptHandler) implements
 * this interface to process one specific "action" from the Request.
 *
 * Design note (OOP - polymorphism & abstraction):
 *   AppServer/ClientHandler does not need to know HOW each action is
 *   processed - it simply looks up the correct RequestHandler for the
 *   action name and calls handle(request). This makes it easy to add new
 *   features (e.g. RUN_EXPERIMENT, LIST_REELS, GET_NUTRITION_RESULT) by
 *   creating new classes that implement this interface, without modifying
 *   the server's connection-handling code.
 */
public interface RequestHandler {

    /**
     * Processes the given request and returns a response to send back
     * to the client.
     *
     * @param request the parsed request received from the client
     * @return the response to serialize and send back to the client
     */
    Response handle(Request request);
}
