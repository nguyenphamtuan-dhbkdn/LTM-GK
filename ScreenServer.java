// PS C:\Users\Tuan\OneDrive - The University of Technology\Documents\NetBeansProjects\lapTrinhMang_25\src\_24_09> keytool -genkey -alias screenshare -keyalg RSA -keystore keystore.jks -keysize 2048
// Enter keystore password:  
// Re-enter new password: // 123456789Hh@
// Enter the distinguished name. Provide a single dot (.) to leave a sub-component empty or press ENTER to use the default value in braces.
// What is your first and last name?
// What is the name of your organizational unit?
// What is the name of your organization?
// What is the name of your City or Locality?
// What is the name of your State or Province?
// What is the two-letter country code for this unit?
// Is CN=Pham Tuan, OU=ABC, O=ABC, L=ABC, ST=ABC, C=ABC correct?
//   [no]:  yes
// Generating 2,048 bit RSA key pair and self-signed certificate (SHA384withRSA) with a validity of 90 days
//         for: CN=Pham Tuan, OU=ABC, O=ABC, L=ABC, ST=ABC, C=ABC
// PS C:\Users\Tuan\OneDrive - The University of Technology\Documents\NetBeansProjects\lapTrinhMang_25\src\_24_09> 
import javax.imageio.ImageIO;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSocket;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public class ScreenServer {
    // --- CẤU HÌNH ---
    private static final int VIDEO_PORT = 2345;
    private static final int CONTROL_PORT = 2346;
    private static final String KEYSTORE_PASS = "123456789Hh@"; // Mật khẩu bạn đã tạo
    private static final int MIN_FPS = 5;
    private static final int MAX_FPS = 30;

    public static final List<ClientHandler> clients = new CopyOnWriteArrayList<>();
    private static final AtomicInteger adaptiveDelay = new AtomicInteger(1000 / MAX_FPS);
    private static Robot robot;

    public static void main(String[] args) throws Exception {
        System.setProperty("javax.net.ssl.keyStore", "keystore.jks");
        System.setProperty("javax.net.ssl.keyStorePassword", KEYSTORE_PASS);
        robot = new Robot();

        // Luồng điều chỉnh FPS
        new Thread(ScreenServer::adjustFps).start();

        // Luồng sản xuất và gửi frame video
        new Thread(new ScreenProducer()).start();

        // Luồng lắng nghe kết nối điều khiển
        new Thread(ScreenServer::startControlServer).start();
        
        // Luồng chính lắng nghe kết nối video
        startVideoServer();
    }

    private static void startVideoServer() {
        try {
            SSLServerSocketFactory ssf = (SSLServerSocketFactory) SSLServerSocketFactory.getDefault();
            SSLServerSocket serverSocket = (SSLServerSocket) ssf.createServerSocket(VIDEO_PORT);
            System.out.println("Secure Video Server started on port " + VIDEO_PORT);

            while (true) {
                SSLSocket clientSocket = (SSLSocket) serverSocket.accept();
                System.out.println("New video client connected: " + clientSocket.getInetAddress());
                ClientHandler handler = new ClientHandler(clientSocket);
                clients.add(handler);
                new Thread(handler).start();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void startControlServer() {
        try (ServerSocket controlServerSocket = new ServerSocket(CONTROL_PORT)) {
            System.out.println("Control Server started on port " + CONTROL_PORT);
            while (true) {
                Socket controlSocket = controlServerSocket.accept();
                System.out.println("New control client connected: " + controlSocket.getInetAddress());
                new Thread(() -> handleControlCommands(controlSocket)).start();
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private static void handleControlCommands(Socket socket) {
        try (DataInputStream dis = new DataInputStream(socket.getInputStream())) {
            while (true) {
                int command = dis.readInt();
                switch (command) {
                    case 1: // Mouse Press
                        robot.mousePress(dis.readInt());
                        break;
                    case 2: // Mouse Release
                        robot.mouseRelease(dis.readInt());
                        break;
                    case 3: // Mouse Move
                        robot.mouseMove(dis.readInt(), dis.readInt());
                        break;
                    case 4: // Key Press
                        robot.keyPress(dis.readInt());
                        break;
                    case 5: // Key Release
                        robot.keyRelease(dis.readInt());
                        break;
                }
            }
        } catch (IOException e) {
            System.out.println("Control client disconnected.");
        }
    }
    
    // Luồng theo dõi và điều chỉnh FPS dựa trên độ trễ của client
    private static void adjustFps() {
        while (true) {
            int maxQueueSize = 0;
            if (!clients.isEmpty()) {
                for (ClientHandler client : clients) {
                    if (client.getQueueSize() > maxQueueSize) {
                        maxQueueSize = client.getQueueSize();
                    }
                }
            }

            // Nếu có client bị lag (queue > 50% capacity), giảm FPS
            if (maxQueueSize > ClientHandler.QUEUE_CAPACITY / 2) {
                int currentDelay = adaptiveDelay.get();
                adaptiveDelay.set(Math.min(1000 / MIN_FPS, currentDelay + 10)); // Giảm FPS
            } else { // Ngược lại, tăng FPS dần
                int currentDelay = adaptiveDelay.get();
                adaptiveDelay.set(Math.max(1000 / MAX_FPS, currentDelay - 5)); // Tăng FPS
            }
            
            // In FPS hiện tại để theo dõi
            // System.out.println("Current FPS: " + (1000 / adaptiveDelay.get()));

            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
    
    // Lớp sản xuất frame
    static class ScreenProducer implements Runnable {
        @Override
        public void run() {
            Rectangle captureArea = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
            while (true) {
                try {
                    BufferedImage image = robot.createScreenCapture(captureArea);
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    ImageIO.write(image, "jpg", baos);
                    byte[] frameData = baos.toByteArray();

                    for (ClientHandler client : clients) {
                        client.sendFrame(frameData);
                    }
                    Thread.sleep(adaptiveDelay.get());
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }
}


// Lớp xử lý cho mỗi client video
class ClientHandler implements Runnable {
    public static final int QUEUE_CAPACITY = 10;
    private final SSLSocket socket;
    private final ByteArrayOutputStream frameQueue = new ByteArrayOutputStream();
    private int queueSize = 0;

    public ClientHandler(SSLSocket socket) {
        this.socket = socket;
    }

    public synchronized void sendFrame(byte[] frameData) {
        if (queueSize > QUEUE_CAPACITY) { // Nếu quá tải, bỏ qua frame cũ
            frameQueue.reset();
            queueSize = 0;
        }
        try {
            frameQueue.write(frameData);
            queueSize++;
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public synchronized int getQueueSize() {
        return queueSize;
    }

    @Override
    public void run() {
        try (DataOutputStream dos = new DataOutputStream(socket.getOutputStream())) {
            while (socket.isConnected()) {
                byte[] dataToSend;
                synchronized(this) {
                    if (frameQueue.size() == 0) {
                        continue;
                    }
                    dataToSend = frameQueue.toByteArray();
                    frameQueue.reset();
                    queueSize = 0;
                }
                
                dos.writeInt(dataToSend.length);
                dos.write(dataToSend);
                dos.flush();
                Thread.sleep(1); // Tránh busy-waiting
            }
        } catch (IOException | InterruptedException e) {
            System.out.println("Video client disconnected: " + socket.getInetAddress());
        } finally {
            ScreenServer.clients.remove(this);
            try {
                socket.close();
            } catch (IOException ioException) {
                // ignore
            }
        }
    }
}