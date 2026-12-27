package lunarviewer;

import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Minimal bounded protobuf wire codec; unknown fields are retained/skipped without guessing their
 * meaning.
 */
public final class Proto {
  private final Map<Integer, List<byte[]>> bytes = new HashMap<>();
  private final Map<Integer, Long> nums = new HashMap<>();
  private final Map<Integer, List<Long>> repeatedNums = new HashMap<>();
  private byte[] encoded = new byte[0];

  public byte[] encoded() {
    return encoded.clone();
  }

  public List<Integer> ints(int field) throws IOException {
    List<Integer> result = new ArrayList<>();
    for (long value : repeatedNums.getOrDefault(field, Collections.emptyList()))
      result.add((int) value);
    for (byte[] packed : all(field)) {
      ByteBuffer in = ByteBuffer.wrap(packed);
      try {
        while (in.hasRemaining()) result.add((int) read(in));
      } catch (BufferUnderflowException error) {
        throw new IOException("Truncated packed integer");
      }
    }
    return result;
  }

  /** Preserve untouched fields when editing a server outfit, including unknown newer fields. */
  public byte[] without(int... fields) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteBuffer in = ByteBuffer.wrap(encoded).order(ByteOrder.LITTLE_ENDIAN);
    while (in.hasRemaining()) {
      int start = in.position();
      long tag = read(in);
      int field = (int) (tag >>> 3);
      switch ((int) (tag & 7)) {
        case 0:
          read(in);
          break;
        case 1:
          in.position(in.position() + 8);
          break;
        case 5:
          in.position(in.position() + 4);
          break;
        case 2:
          int length = (int) read(in);
          in.position(in.position() + length);
          break;
        default:
          throw new IOException("Invalid stored protobuf");
      }
      boolean keep = true;
      for (int removed : fields) if (field == removed) keep = false;
      if (keep) out.write(encoded, start, in.position() - start);
    }
    return out.toByteArray();
  }

  public static Proto parse(byte[] data) throws IOException {
    if (data.length > 4 * 1024 * 1024) throw new IOException("Oversized protobuf");
    Proto p = new Proto();
    p.encoded = data.clone();
    ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
    try {
      while (b.hasRemaining()) {
        long tag = read(b);
        int f = (int) (tag >>> 3);
        if (f < 1) throw new IOException("Invalid field");
        switch ((int) (tag & 7)) {
          case 0:
            long number = read(b);
            p.nums.put(f, number);
            p.repeatedNums.computeIfAbsent(f, k -> new ArrayList<>()).add(number);
            break;
          case 1:
            p.nums.put(f, b.getLong());
            break;
          case 5:
            p.nums.put(f, (long) b.getInt());
            break;
          case 2:
            long len = read(b);
            if (len < 0 || len > b.remaining()) throw new IOException("Truncated field");
            byte[] v = new byte[(int) len];
            b.get(v);
            p.bytes.computeIfAbsent(f, k -> new ArrayList<byte[]>()).add(v);
            break;
          default:
            throw new IOException("Unsupported wire type");
        }
      }
    } catch (BufferUnderflowException e) {
      throw new IOException("Truncated protobuf");
    }
    return p;
  }

  private static long read(ByteBuffer b) throws IOException {
    long v = 0;
    for (int s = 0; s < 64; s += 7) {
      int n = b.get() & 255;
      if (s == 63 && (n & 254) != 0) throw new IOException("Varint overflow");
      v |= (long) (n & 127) << s;
      if ((n & 128) == 0) return v;
    }
    throw new IOException("Invalid varint");
  }

  public byte[] data(int f) {
    List<byte[]> x = bytes.get(f);
    return x == null ? new byte[0] : x.get(x.size() - 1);
  }

  public List<byte[]> all(int f) {
    return bytes.getOrDefault(f, Collections.<byte[]>emptyList());
  }

  public boolean has(int f) {
    return bytes.containsKey(f) || nums.containsKey(f);
  }

  public Proto msg(int f) throws IOException {
    return parse(data(f));
  }

  public String text(int f) {
    return new String(data(f), StandardCharsets.UTF_8);
  }

  public long num(int f) {
    return nums.getOrDefault(f, 0L);
  }

  public UUID uuid() {
    return new UUID(num(1), num(2));
  }

  /** Google's Struct/Value encoding preserves cosmetic option types. */
  public Map<String, Object> struct() throws IOException {
    return struct(0);
  }

  private Map<String, Object> struct(int depth) throws IOException {
    if (depth > 16) throw new IOException("Option nesting limit exceeded");
    Map<String, Object> result = new LinkedHashMap<>();
    for (byte[] field : all(1)) {
      Proto entry = parse(field);
      result.put(entry.text(1), entry.msg(2).value(depth + 1));
    }
    return result;
  }

  private Object value(int depth) throws IOException {
    if (depth > 16) throw new IOException("Option nesting limit exceeded");
    if (has(2)) return Double.longBitsToDouble(num(2));
    if (has(3)) return text(3);
    if (has(4)) return num(4) != 0;
    if (has(5)) return msg(5).struct(depth + 1);
    if (has(6)) {
      List<Object> result = new ArrayList<>();
      for (byte[] item : msg(6).all(1)) result.add(parse(item).value(depth + 1));
      return result;
    }
    return null;
  }

  /**
   * Encodes a Struct (field 1: entries of key 1 and Value 2) as protobuf-java writes one, entries in map order. A
   * Value is null (1), a double (2), text (3), a boolean (4), a nested Struct (5) or a list (6).
   */
  public static byte[] struct(Map<String, ?> fields) {
    Writer out = write();
    fields.forEach((key, value) -> out.bytes(1, write().text(1, key).bytes(2, value(value)).build()));
    return out.build();
  }

  private static byte[] value(Object value) {
    Writer out = write();
    if (value == null) out.number(1, 0);
    else if (value instanceof Number n) out.fixed(2, Double.doubleToLongBits(n.doubleValue()));
    else if (value instanceof Boolean on) out.number(4, on ? 1 : 0);
    else if (value instanceof Map<?, ?> map) {
      Map<String, Object> nested = new LinkedHashMap<>();
      map.forEach((k, v) -> nested.put(String.valueOf(k), v));
      out.bytes(5, struct(nested));
    } else if (value instanceof List<?> list) {
      Writer items = write();
      for (Object item : list) items.bytes(1, value(item));
      out.bytes(6, items.build());
    } else out.text(3, String.valueOf(value));
    return out.build();
  }

  public static Writer write() {
    return new Writer();
  }

  public static byte[] uuid(UUID u) {
    return write()
        .fixed(1, u.getMostSignificantBits())
        .fixed(2, u.getLeastSignificantBits())
        .build();
  }

  public static final class Writer {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();

    private void v(long n) {
      while ((n & ~127L) != 0) {
        out.write((int) n & 127 | 128);
        n >>>= 7;
      }
      out.write((int) n);
    }

    public Writer raw(byte[] bytes) {
      out.write(bytes, 0, bytes.length);
      return this;
    }

    public Writer bytes(int f, byte[] b) {
      v(f * 8L + 2);
      v(b.length);
      out.write(b, 0, b.length);
      return this;
    }

    public Writer text(int f, String s) {
      return bytes(f, s.getBytes(StandardCharsets.UTF_8));
    }

    public Writer number(int f, long n) {
      v(f * 8L);
      v(n);
      return this;
    }

    public Writer floating(int field, float value) {
      v(field * 8L + 5);
      int bits = Float.floatToIntBits(value);
      for (int i = 0; i < 4; i++) {
        out.write(bits & 255);
        bits >>>= 8;
      }
      return this;
    }

    public Writer fixed(int f, long n) {
      v(f * 8L + 1);
      for (int i = 0; i < 8; i++) {
        out.write((int) n & 255);
        n >>>= 8;
      }
      return this;
    }

    public byte[] build() {
      return out.toByteArray();
    }
  }
}
