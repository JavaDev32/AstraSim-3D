package org.example;

import java.io.*;
import java.net.*;
import java.util.ArrayList;

public class Server {
    private static final int PORT = 5000;
    private static final ArrayList<ClientHandler> handlers = new ArrayList<>();

    public static void main(String[] args) throws IOException {
        try (ServerSocket serversocket = new ServerSocket(PORT)) {
            System.out.println("AstraSim-3D Multiplayer Server listening on port " + PORT + "...");
            while (true) {
                Socket client = serversocket.accept();
                System.out.println("Player connected: " + client.getRemoteSocketAddress());
                ClientHandler clientHandler = new ClientHandler(client);
                synchronized (handlers) {
                    handlers.add(clientHandler);
                }
                clientHandler.start();
            }
        }
    }

    static class ClientHandler extends Thread {
        private final Socket socket;
        private final PrintWriter writer;
        private final BufferedReader reader;
        private final String playerId;

        public ClientHandler(Socket socket) throws IOException {
            this.socket = socket;
            this.playerId = String.valueOf(socket.getPort());
            this.writer = new PrintWriter(socket.getOutputStream(), true);
            this.reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
        }

        @Override
        public void run() {
            try {
                String message;
                while ((message = reader.readLine()) != null) {
                    String packet = playerId + ":" + message;
                    synchronized (handlers) {
                        for (ClientHandler h : handlers) {
                            if (h != this) {
                                h.writer.println(packet);
                            }
                        }
                    }
                }
            } catch (IOException ignored) {
            } finally {
                System.out.println("Player disconnected: " + playerId);
                synchronized (handlers) {
                    handlers.remove(this);
                    for (ClientHandler h : handlers) {
                        h.writer.println("REMOVE:" + playerId);
                    }
                }
            }
        }
        public void connectToServer() {

    }
}
}
