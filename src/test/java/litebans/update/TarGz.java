package litebans.update;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;

/**
 * Builds a gzipped tar archive for tests.
 *
 * <p>{@code litebans.lib.compress} only vendors the reading half of Apache Commons Compress, so the
 * test suite writes the (very small, POSIX ustar) format itself instead of adding a dependency.
 */
final class TarGz {
   private static final int BLOCK = 512;

   private TarGz() {
   }

   /** @param entries alternating names ({@link String}) and contents ({@code byte[]}) */
   static byte[] archive(Object... entries) throws IOException {
      ByteArrayOutputStream raw = new ByteArrayOutputStream();

      for (int index = 0; index < entries.length; index += 2) {
         String name = (String)entries[index];
         byte[] content = (byte[])entries[index + 1];
         raw.write(header(name, content.length));
         raw.write(content);
         int padding = content.length % BLOCK;
         if (padding != 0) {
            raw.write(new byte[BLOCK - padding]);
         }
      }

      // Two empty blocks terminate a tar archive.
      raw.write(new byte[BLOCK * 2]);

      ByteArrayOutputStream compressed = new ByteArrayOutputStream();
      GZIPOutputStream gzip = new GZIPOutputStream(compressed);
      try {
         gzip.write(raw.toByteArray());
      } finally {
         gzip.close();
      }

      return compressed.toByteArray();
   }

   private static byte[] header(String name, long size) {
      byte[] header = new byte[BLOCK];
      byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
      System.arraycopy(nameBytes, 0, header, 0, Math.min(nameBytes.length, 100));
      octal(header, 100, 8, 0644L);          // mode
      octal(header, 108, 8, 0L);             // uid
      octal(header, 116, 8, 0L);             // gid
      octal(header, 124, 12, size);          // size
      octal(header, 136, 12, 0L);            // mtime
      header[156] = '0';                     // regular file
      byte[] magic = "ustar\u0000".getBytes(StandardCharsets.US_ASCII);
      System.arraycopy(magic, 0, header, 257, 6);
      header[263] = '0';
      header[264] = '0';                     // version "00"
      // The checksum is computed with the checksum field filled with spaces.
      for (int index = 148; index < 156; index++) {
         header[index] = ' ';
      }

      long sum = 0L;
      for (byte value : header) {
         sum += (long)(value & 0xFF);
      }

      octal(header, 148, 8, sum);
      header[154] = 0;
      header[155] = ' ';
      return header;
   }

   private static void octal(byte[] header, int offset, int length, long value) {
      String octal = Long.toOctalString(value);
      StringBuilder builder = new StringBuilder();
      for (int index = octal.length(); index < length - 1; index++) {
         builder.append('0');
      }

      builder.append(octal);
      byte[] bytes = builder.toString().getBytes(StandardCharsets.US_ASCII);
      System.arraycopy(bytes, 0, header, offset, Math.min(bytes.length, length - 1));
      header[offset + length - 1] = 0;
   }
}
