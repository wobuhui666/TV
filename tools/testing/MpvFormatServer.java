import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executors;

/** Device-local HTTP counterpart to mpv-format-fixture.py, synthetic inputs only. */
public final class MpvFormatServer {
    private static File root;

    public static void main(String[] args) throws Exception {
        root = new File(args[0]).getCanonicalFile();
        int port = Integer.parseInt(args[1]);
        java.util.concurrent.ExecutorService workers = Executors.newFixedThreadPool(12);
        try (ServerSocket server = new ServerSocket(port, 24, InetAddress.getByName("127.0.0.1"))) {
            System.out.println("READY " + port);
            while (true) {
                Socket socket = server.accept();
                workers.submit(() -> { try { serve(socket); } catch (IOException ignored) { } });
            }
        }
    }

    private static void serve(Socket socket) throws IOException {
        try (Socket client = socket) {
            client.setSoTimeout(15_000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
            String request = reader.readLine();
            if (request == null) return;
            String[] requestParts = request.split(" ");
            if (requestParts.length < 2) return;
            String path = requestParts[1].split("\\?", 2)[0];
            String range = null, line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                if (line.toLowerCase(Locale.ROOT).startsWith("range:")) range = line.substring(6).trim();
            }
            OutputStream output = new BufferedOutputStream(client.getOutputStream());
            if (path.equals("/redirect-hls") || path.equals("/redirect-dash")) {
                header(output, "302 Found", "Location: " + (path.endsWith("hls") ? "/hls-wrong.php" : "/dash-wrong.php") + "\r\nContent-Length: 0\r\n");
                output.flush(); return;
            }
            String file = path.substring(1), mime = null;
            switch (path) {
                case "/hls-correct.php": file = "hls/index.m3u8"; mime = "application/vnd.apple.mpegurl"; break;
                case "/hls-wrong.php": case "/playlist.png": file = "hls/index.m3u8"; mime = "image/png"; break;
                case "/hls-text.php": file = "hls/index.m3u8"; mime = "text/plain"; break;
                case "/dash-wrong.php": file = "dash/index.mpd"; mime = "image/png"; break;
                case "/extensionless": file = "avc.mp4"; mime = "application/octet-stream"; break;
                case "/container.php": file = "avc.mkv"; mime = "application/octet-stream"; break;
                case "/mp4-image.php": file = "avc.mp4"; mime = "image/png"; break;
            }
            if (path.startsWith("/image-segments/")) {
                file = "hls/" + path.substring(path.lastIndexOf('/') + 1).replace(".jpg", ".ts"); mime = "image/jpeg";
            }
            File source = new File(root, file).getCanonicalFile();
            if (!source.getPath().startsWith(root.getPath() + "/") || !source.isFile()) {
                header(output, "404 Not Found", "Content-Length: 0\r\n"); output.flush(); return;
            }
            if (mime == null) {
                if (file.endsWith(".m3u8")) mime = "application/vnd.apple.mpegurl";
                else if (file.endsWith(".mpd")) mime = "application/dash+xml";
                else if (file.endsWith(".ts")) mime = "video/mp2t";
                else if (file.endsWith(".m4s")) mime = "video/iso.segment";
                else if (file.endsWith(".mkv")) mime = "video/x-matroska";
                else if (file.endsWith(".flv")) mime = "video/x-flv";
                else if (file.endsWith(".webm")) mime = "video/webm";
                else mime = URLConnection.guessContentTypeFromName(file);
                if (mime == null) mime = "application/octet-stream";
            }
            long size = source.length(), start = 0, end = size - 1;
            if (range != null) {
                if (!range.matches("bytes=[0-9]+-[0-9]*")) {
                    header(output, "416 Range Not Satisfiable", "Content-Length: 0\r\n"); output.flush(); return;
                }
                String[] bounds = range.substring(6).split("-", -1);
                start = Long.parseLong(bounds[0]);
                if (!bounds[1].isEmpty()) end = Math.min(end, Long.parseLong(bounds[1]));
                if (start > end) {
                    header(output, "416 Range Not Satisfiable", "Content-Length: 0\r\n"); output.flush(); return;
                }
            }
            header(output, range == null ? "200 OK" : "206 Partial Content", "Content-Type: " + mime + "\r\nAccept-Ranges: bytes\r\nContent-Length: " + (end-start+1)
                + "\r\n" + (range == null ? "" : "Content-Range: bytes " + start + "-" + end + "/" + size + "\r\n"));
            if (!requestParts[0].equals("HEAD")) {
                try (RandomAccessFile input = new RandomAccessFile(source, "r")) {
                    input.seek(start);
                    byte[] buffer = new byte[65536];
                    long remaining = end - start + 1;
                    while (remaining > 0) {
                        int count = input.read(buffer, 0, (int)Math.min(buffer.length, remaining));
                        if (count < 0) break;
                        output.write(buffer, 0, count); remaining -= count;
                    }
                }
            }
            output.flush();
        }
    }

    private static void header(OutputStream output, String status, String fields) throws IOException {
        output.write(("HTTP/1.0 " + status + "\r\nConnection: close\r\n" + fields + "\r\n").getBytes(StandardCharsets.US_ASCII));
    }
}
