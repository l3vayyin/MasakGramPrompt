package edu.utem.ftmk.server;

import com.google.gson.Gson;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * ClientHandler manages the TCP connection for ONE connected client.
 *
 * AppServer creates a new ClientHandler (running on its own thread) for
 * every client that connects, so multiple clients (e.g. multiple dashboard
 * users, or multiple group members testing at once) can be served at the
 * same time without blocking each other.
 *
 * Protocol:
 *   - Each Request and Response is sent as a single line of JSON,
 *     terminated by a newline character ('\n').
 *   - The connection stays open and can handle multiple
 *     request/response exchanges until the client disconnects.
 *
 * Design note (OOP - encapsulation):
 *   This class hides all the socket I/O and JSON (de)serialization details.
 *   RequestHandler implementations never need to touch the Socket directly.
 */
public class ClientHandler implements Runnable {

    private final Socket clientSocket;
    private final Map<String, RequestHandler> handlers;
    private final Gson gson = new Gson();

    /**
     * @param clientSocket the accepted socket for this client connection
     * @param handlers     a map from action name (e.g. "PING") to the
     *                      RequestHandler that processes it
     */
    public ClientHandler(Socket clientSocket, Map<String, RequestHandler> handlers) {
        this.clientSocket = clientSocket;
        this.handlers = handlers;
    }

    @Override
    public void run() {
        String clientAddress = clientSocket.getRemoteSocketAddress().toString();
        System.out.println("[ClientHandler] Connected: " + clientAddress);

        try (
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(clientSocket.getInputStream(), StandardCharsets.UTF_8));
                PrintWriter out = new PrintWriter(
                        clientSocket.getOutputStream(), true, StandardCharsets.UTF_8)
        ) {
            String line;
            // Keep reading requests on this connection until the client
            // closes it (readLine returns null) or an error occurs.
            while ((line = in.readLine()) != null) {
                Response response = processLine(line);
                String json = gson.toJson(response);
                out.println(json); // println adds the '\n' the client expects
            }
        } catch (IOException e) {
            System.out.println("[ClientHandler] Connection error with "
                    + clientAddress + ": " + e.getMessage());
        } finally {
            closeQuietly();
            System.out.println("[ClientHandler] Disconnected: " + clientAddress);
        }
    }

    /**
     * Parses one line of JSON into a Request, dispatches it to the
     * correct RequestHandler based on the action name, and returns
     * the resulting Response.
     */
    private Response processLine(String line) {
        Request request;
        try {
            request = gson.fromJson(line, Request.class);
        } catch (Exception e) {
            return Response.error("Invalid JSON request: " + e.getMessage());
        }

        if (request == null || request.getAction() == null) {
            return Response.error("Request missing 'action' field");
        }

        RequestHandler handler = handlers.get(request.getAction());
        if (handler == null) {
            return Response.error("Unknown action: " + request.getAction());
        }

        try {
            return handler.handle(request);
        } catch (Exception e) {
            // Catch-all so one bad request never crashes the connection
            return Response.error("Server error: " + e.getMessage());
        }
    }

    private void closeQuietly() {
        try {
            clientSocket.close();
        } catch (IOException ignored) {
        }
    }
}
