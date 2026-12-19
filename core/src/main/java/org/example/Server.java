package org.example;
import java.io.*;
import java.net.*;
import java.util.ArrayList;

public class Server extends Thread {
    private static final int PORT = 5000;
    public static void main(String[]args) throws IOException {
        try(ServerSocket serversocket = new ServerSocket(PORT)) {
            ArrayList<ClientHandler> handler = new ArrayList<>();
            boolean a = true;
            while(true) {
                Socket client = serversocket.accept();
                PrintWriter writer = new PrintWriter(client.getOutputStream(), true);
                if(a) {
                    writer.println(client.getInetAddress());
                }
                a = false;
                ClientHandler clientHandler = new ClientHandler(client);
                Thread serverThread = new Thread(clientHandler);
                serverThread.start();
            }
        }
    }
    static class ClientHandler extends Thread {
        private Socket client;
        private PrintWriter writer;
        private BufferedReader reader;

        public ClientHandler(Socket client) throws IOException {
            this.client = client;
            this.writer = new PrintWriter(client.getOutputStream(), true);
            this.reader = new BufferedReader(new InputStreamReader(client.getInputStream()));
        }

        @Override
        public void run() {
            try {
                String message;
                while ((message = reader.readLine()) != null) {
                    System.out.println("Received: " + message);
                }
            } catch (IOException e) {
                System.out.println("Client disconnected.");
            }
        }
    }

}
