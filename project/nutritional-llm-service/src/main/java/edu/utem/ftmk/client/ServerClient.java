package edu.utem.ftmk.client;

import com.google.gson.Gson;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * ServerClient is a reusable helper for sending a single Request to
 * AppServer and receiving the Response, over a fresh TCP connection.
 *
 * Design choice: a new socket connection is opened and closed for every
 * request, rather than keeping one connection open for the GUI's entire
 * lifetime. This keeps connection-state management simple inside a Swing
 * application (no need to track/reconnect a long-lived socket across
 * button clicks), at the small cost of one extra TCP handshake per action
 * - negligible compared to the multi-minute LLM response times in this
 * project.
 *
 * IMPORTANT (GUI thread safety): sendRequest() performs blocking network
 * I/O. NEVER call it directly from a Swing event handler (e.g. inside
 * actionPerformed) - that would freeze the GUI. Always call it from a
 * background thread, such as inside a SwingWorker's doInBackground().
 * See DashboardGUI.java for the pattern used throughout this project.
 */
public class ServerClient {

    private final String host;
    private final int port;
    private final Gson gson = new Gson();

    public ServerClient(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /**
     * Opens a connection to AppServer, sends the given request as one
     * line of JSON, reads back one line of JSON as the response, then
     * closes the connection.
     *
     * @param request the request to send
     * @return the parsed Response from the server
     * @throws IOException if the connection fails, the server is not
     *         reachable, or the response cannot be read
     */
    public Response sendRequest(Request request) throws IOException {
        try (Socket socket = new Socket(host, port);
             PrintWriter out = new PrintWriter(
                     socket.getOutputStream(), true, StandardCharsets.UTF_8);
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
        ) {
            out.println(gson.toJson(request));

            String responseLine = in.readLine();
            if (responseLine == null) {
                throw new IOException("Server closed the connection without responding");
            }

            return gson.fromJson(responseLine, Response.class);
        }
    }
}