import javax.imageio.ImageIO;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.Socket;

public class ScreenClient extends JFrame {
    public static String SERVER_IP = "172.20.10.4";
    private static final int VIDEO_PORT = 2345;
    public static final int CONTROL_PORT = 2346;

    private DrawingPanel drawingPanel;
    private ControlSender controlSender;
    private JLabel statusLabel;
    private long lastFrameTime = 0;
    private int frameCount = 0;

    public ScreenClient() {
        // Yêu cầu nhập IP server khi khởi động
        String ip = JOptionPane.showInputDialog("Enter Server IP:", "172.20.10.4");
        if (ip != null && !ip.trim().isEmpty()) {
            SERVER_IP = ip;
        }

        setTitle("Secure Screen Viewer - " + SERVER_IP);
        setSize(1024, 768);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        drawingPanel = new DrawingPanel();
        add(drawingPanel, BorderLayout.CENTER);

        statusLabel = new JLabel("Connecting...");
        add(statusLabel, BorderLayout.SOUTH);
        
        // Luồng gửi tín hiệu điều khiển
        try {
            controlSender = new ControlSender();
            drawingPanel.addControlSender(controlSender);
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this, "Failed to connect to control port.", "Error", JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }

        // Luồng nhận video
        startVideoReceiver();
        
        setVisible(true);
    }

    private void startVideoReceiver() {
        // Cấu hình để tin tưởng chứng chỉ tự ký của server
        System.setProperty("javax.net.ssl.trustStore", "keystore.jks");
        System.setProperty("javax.net.ssl.trustStorePassword", "123456789Hh@");

        new Thread(() -> {
            try {
                SSLSocketFactory ssf = (SSLSocketFactory) SSLSocketFactory.getDefault();
                SSLSocket socket = (SSLSocket) ssf.createSocket(SERVER_IP, VIDEO_PORT);
                
                SwingUtilities.invokeLater(() -> statusLabel.setText("Connected. Receiving video..."));
                
                DataInputStream dis = new DataInputStream(socket.getInputStream());
                while (socket.isConnected()) {
                    int len = dis.readInt();
                    if (len > 0) {
                        byte[] frameData = new byte[len];
                        dis.readFully(frameData, 0, len);
                        ByteArrayInputStream bais = new ByteArrayInputStream(frameData);
                        BufferedImage image = ImageIO.read(bais);
                        drawingPanel.setImage(image);
                        
                        // Cập nhật FPS trên status bar
                        updateFPS();
                    }
                }
            } catch (IOException e) {
                SwingUtilities.invokeLater(() -> statusLabel.setText("Connection lost."));
                e.printStackTrace();
            }
        }).start();
    }
    
    private void updateFPS() {
        frameCount++;
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastFrameTime >= 1000) {
            final int fps = frameCount;
            SwingUtilities.invokeLater(() -> statusLabel.setText("Connected | Resolution: " + drawingPanel.getServerResolution() + " | FPS: " + fps));
            frameCount = 0;
            lastFrameTime = currentTime;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(ScreenClient::new);
    }
}

// Panel hiển thị và bắt sự kiện
class DrawingPanel extends JPanel implements MouseListener, MouseMotionListener, KeyListener {
    private BufferedImage currentImage;
    private ControlSender controlSender;
    private Dimension serverScreenSize;

    public DrawingPanel() {
        setFocusable(true); // Để nhận sự kiện phím
        addMouseListener(this);
        addMouseMotionListener(this);
        addKeyListener(this);
    }
    
    public void addControlSender(ControlSender sender) {
        this.controlSender = sender;
    }

    public void setImage(BufferedImage image) {
        if (image != null) {
            if (serverScreenSize == null) {
                serverScreenSize = new Dimension(image.getWidth(), image.getHeight());
            }
            this.currentImage = image;
            repaint();
        }
    }

    public String getServerResolution() {
        return serverScreenSize != null ? serverScreenSize.width + "x" + serverScreenSize.height : "N/A";
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (currentImage != null) {
            g.drawImage(currentImage, 0, 0, getWidth(), getHeight(), null);
        } else {
            g.drawString("Waiting for image...", 50, 50);
        }
    }
    
    // --- XỬ LÝ SỰ KIỆN ĐIỀU KHIỂN ---
    private Point scalePoint(Point p) {
        if (serverScreenSize == null) return p;
        int scaledX = (int) (p.x * (serverScreenSize.getWidth() / getWidth()));
        int scaledY = (int) (p.y * (serverScreenSize.getHeight() / getHeight()));
        return new Point(scaledX, scaledY);
    }

    @Override
    public void mousePressed(MouseEvent e) {
        controlSender.sendMousePress(e.getButton() == MouseEvent.BUTTON1 ? InputEvent.BUTTON1_DOWN_MASK : InputEvent.BUTTON3_DOWN_MASK);
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        controlSender.sendMouseRelease(e.getButton() == MouseEvent.BUTTON1 ? InputEvent.BUTTON1_DOWN_MASK : InputEvent.BUTTON3_DOWN_MASK);
    }

    @Override
    public void mouseMoved(MouseEvent e) {
        Point scaledPoint = scalePoint(e.getPoint());
        controlSender.sendMouseMove(scaledPoint.x, scaledPoint.y);
    }

    @Override
    public void keyPressed(KeyEvent e) {
        controlSender.sendKeyPress(e.getKeyCode());
    }

    @Override
    public void keyReleased(KeyEvent e) {
        controlSender.sendKeyRelease(e.getKeyCode());
    }
    
    // Các phương thức không dùng đến
    @Override public void mouseClicked(MouseEvent e) {}
    @Override public void mouseEntered(MouseEvent e) {}
    @Override public void mouseExited(MouseEvent e) {}
    @Override public void mouseDragged(MouseEvent e) { mouseMoved(e); } // Kéo chuột cũng là di chuyển
    @Override public void keyTyped(KeyEvent e) {}
}

// Lớp gửi tín hiệu điều khiển
class ControlSender {
    private DataOutputStream dos;
    private Socket socket;

    public ControlSender() throws IOException {
        socket = new Socket(ScreenClient.SERVER_IP, ScreenClient.CONTROL_PORT);
        dos = new DataOutputStream(socket.getOutputStream());
    }

    public void sendMousePress(int buttons) { sendCommand(1, buttons); }
    public void sendMouseRelease(int buttons) { sendCommand(2, buttons); }
    public void sendKeyPress(int keyCode) { sendCommand(4, keyCode); }
    public void sendKeyRelease(int keyCode) { sendCommand(5, keyCode); }

    public void sendMouseMove(int x, int y) {
        try {
            dos.writeInt(3); // Command for Move
            dos.writeInt(x);

            dos.writeInt(y);
            dos.flush();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
    
    private void sendCommand(int command, int value) {
        try {
            dos.writeInt(command);
            dos.writeInt(value);
            dos.flush();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}