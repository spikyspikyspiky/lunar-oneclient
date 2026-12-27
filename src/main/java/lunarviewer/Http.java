package lunarviewer;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * One HTTP request with the mod's defaults: no redirects, 10-second timeouts and a size limit on
 * the body. Usage: {@code Http.get(url).header("User-Agent", Backend.agent()).bytes(limit)}.
 */
final class Http {
  private final String url;
  private final String body;
  private final Map<String, String> headers = new LinkedHashMap<>();
  private int timeout = 10000;

  private Http(String url, String body) {
    this.url = url;
    this.body = body;
  }

  static Http get(String url) {
    return new Http(url, null);
  }

  /** A POST with a JSON body. */
  static Http post(String url, String json) {
    return new Http(url, json).header("Content-Type", "application/json");
  }

  Http header(String name, String value) {
    headers.put(name, value);
    return this;
  }

  /** Connect and read timeout in milliseconds. */
  Http timeout(int millis) {
    timeout = millis;
    return this;
  }

  /** The body of a 200 response. Any other status, or a body over {@code limit} bytes, throws. */
  byte[] bytes(int limit) throws IOException {
    HttpURLConnection connection = open();
    try {
      send(connection);
      int code = connection.getResponseCode();
      if (code != 200) throw new IOException("HTTP " + code);
      try (InputStream in = connection.getInputStream()) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] block = new byte[8192];
        int count;
        while ((count = in.read(block)) != -1) {
          if (out.size() + count > limit) throw new IOException("Response exceeds " + limit + " bytes");
          out.write(block, 0, count);
        }
        return out.toByteArray();
      }
    } finally {
      connection.disconnect();
    }
  }

  /** Streams the body of a 200 response into {@code out}. Any other status, or a body over {@code limit} bytes, throws. */
  void copy(OutputStream out, long limit) throws IOException {
    HttpURLConnection connection = open();
    try {
      send(connection);
      int code = connection.getResponseCode();
      if (code != 200) throw new IOException("HTTP " + code);
      try (InputStream in = connection.getInputStream()) {
        byte[] block = new byte[65536];
        long total = 0;
        int count;
        while ((count = in.read(block)) != -1) {
          if ((total += count) > limit) throw new IOException("Response exceeds " + limit + " bytes");
          out.write(block, 0, count);
        }
      }
    } finally {
      connection.disconnect();
    }
  }

  String text(int limit) throws IOException {
    return new String(bytes(limit), StandardCharsets.UTF_8);
  }

  JsonElement json(int limit) throws IOException {
    try {
      return new JsonParser().parse(text(limit));
    } catch (RuntimeException malformed) {
      throw new IOException("Invalid JSON response", malformed);
    }
  }

  /** The {@code Location} of a 3xx response, without following it; null for any other status. */
  String redirect() throws IOException {
    HttpURLConnection connection = open();
    try {
      send(connection);
      return connection.getResponseCode() / 100 == 3 ? connection.getHeaderField("Location") : null;
    } finally {
      connection.disconnect();
    }
  }

  private HttpURLConnection open() throws IOException {
    if (!Viewer.on) throw Viewer.switchedOff();
    URL target = new URL(url);
    Viewer.logRequest((body == null ? "GET " : "POST ") + target.getHost() + target.getPath());
    HttpURLConnection connection = (HttpURLConnection) target.openConnection();
    connection.setConnectTimeout(timeout);
    connection.setReadTimeout(timeout);
    connection.setInstanceFollowRedirects(false);
    headers.forEach(connection::setRequestProperty);
    return connection;
  }

  private void send(HttpURLConnection connection) throws IOException {
    if (body != null) {
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      connection.setRequestMethod("POST");
      connection.setDoOutput(true);
      connection.setFixedLengthStreamingMode(bytes.length);
      try (OutputStream out = connection.getOutputStream()) {
        out.write(bytes);
      }
    }
  }
}
