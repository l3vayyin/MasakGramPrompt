package edu.utem.ftmk.protocol;

import java.util.HashMap;
import java.util.Map;

/**
 * Response represents a single message sent from the Server (Application
 * Logic) back to the Client (Dashboard) over the TCP socket, in reply to
 * a Request.
 *
 * The object is serialized to a single line of JSON before being sent.
 *
 * Example JSON sent over the socket:
 *   {"status":"OK","message":"pong","data":{}}
 *   {"status":"ERROR","message":"Model not found","data":{}}
 */
public class Response {

    /** "OK" if the action succeeded, "ERROR" if something went wrong. */
    private String status;

    /** Human-readable message (error details, or a short result summary). */
    private String message;

    /** Result data as key-value pairs (e.g. the LLM's response text,
     *  a list of reel IDs encoded as a comma-separated string, etc.) */
    private Map<String, String> data;

    /** Default constructor required by Gson for deserialization. */
    public Response() {
        this.data = new HashMap<>();
    }

    private Response(String status, String message) {
        this.status = status;
        this.message = message;
        this.data = new HashMap<>();
    }

    /** Creates a successful response with the given message. */
    public static Response ok(String message) {
        return new Response("OK", message);
    }

    /** Creates an error response with the given message. */
    public static Response error(String message) {
        return new Response("ERROR", message);
    }

    /** Adds a key-value pair to the response's data map (builder style). */
    public Response addData(String key, String value) {
        this.data.put(key, value);
        return this;
    }

    public String getStatus() {
        return status;
    }

    public String getMessage() {
        return message;
    }

    public Map<String, String> getData() {
        return data;
    }

    public boolean isOk() {
        return "OK".equals(status);
    }
}
