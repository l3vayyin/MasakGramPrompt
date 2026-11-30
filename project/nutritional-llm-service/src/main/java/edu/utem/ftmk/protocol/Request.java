package edu.utem.ftmk.protocol;

import java.util.HashMap;
import java.util.Map;

/**
 * Request represents a single message sent from the Client (Dashboard)
 * to the Server (Application Logic) over the TCP socket.
 *
 * The object is serialized to a single line of JSON before being sent,
 * and deserialized back into this class on the server side.
 *
 * Example JSON sent over the socket:
 *   {"action":"PING","params":{}}
 *   {"action":"RUN_LLM_PROMPT","params":{"modelName":"llama3.1:8b","prompt":"Hello"}}
 *
 * Design note (OOP):
 *   Using a single generic Request class with an "action" field + a
 *   params map keeps the protocol simple and extensible - new actions
 *   can be added without changing this class. Each action is then routed
 *   to its own RequestHandler implementation (polymorphism).
 */
public class Request {

    /** The name of the action the server should perform.
     *  Each action corresponds to one RequestHandler implementation
     *  (see edu.utem.ftmk.server.handlers package). */
    private String action;

    /** Key-value parameters for the action (e.g. reelId, modelName, prompt). */
    private Map<String, String> params;

    /** Default constructor required by Gson for deserialization. */
    public Request() {
        this.params = new HashMap<>();
    }

    public Request(String action) {
        this.action = action;
        this.params = new HashMap<>();
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public Map<String, String> getParams() {
        return params;
    }

    public void setParams(Map<String, String> params) {
        this.params = params;
    }

    /** Convenience method to fetch a single parameter value by key. */
    public String getParam(String key) {
        return params.get(key);
    }

    /** Convenience method to add a single parameter (used by the client). */
    public Request addParam(String key, String value) {
        this.params.put(key, value);
        return this;
    }
}
