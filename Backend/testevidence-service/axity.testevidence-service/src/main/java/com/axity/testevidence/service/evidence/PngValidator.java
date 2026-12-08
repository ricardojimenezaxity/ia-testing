package com.axity.testevidence.service.evidence;

import com.axity.testevidence.commons.evidence.EvidenceFailure;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Inflater;
import java.util.zip.DataFormatException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Bounded structural, CRC, zlib, scanline and decoder validation. No metadata extraction. */
public final class PngValidator {
  public static final int MAX_BYTES = 5 * 1024 * 1024;
  private static final byte[] SIGNATURE = {(byte)137,80,78,71,13,10,26,10};
  private PngValidator() { }

  public static synchronized void validate(byte[] bytes) {
    try { inspect(bytes); }
    catch (EvidenceFailure ex) { throw ex; }
    catch (Exception ex) { throw new EvidenceFailure(422); }
  }

  private static void inspect(byte[] b) throws Exception {
    if (b.length > MAX_BYTES) throw new EvidenceFailure(413);
    if (b.length < 45 || !Arrays.equals(Arrays.copyOf(b,8), SIGNATURE)) invalid();
    int pos=8, width=0, height=0, bits=0, color=-1, interlace=0, paletteEntries=0;
    boolean header=false, palette=false, data=false, dataEnded=false, end=false;
    var compressed = new ByteArrayOutputStream();
    var ancillary = new java.util.HashSet<String>();
    while (pos < b.length) {
      if (end || b.length-pos < 12) invalid();
      int length = ByteBuffer.wrap(b,pos,4).getInt();
      if (length < 0 || length > b.length-pos-12) invalid();
      String type = new String(b,pos+4,4,java.nio.charset.StandardCharsets.US_ASCII);
      if (!type.matches("[A-Za-z]{4}") || !Character.isUpperCase(type.charAt(2))) invalid();
      CRC32 crc = new CRC32(); crc.update(b,pos+4,length+4);
      if ((int)crc.getValue() != ByteBuffer.wrap(b,pos+8+length,4).getInt()) invalid();
      int start=pos+8;
      if (!header && !type.equals("IHDR")) invalid();
      if (data && !type.equals("IDAT")) dataEnded=true;
      switch (type) {
        case "IHDR" -> {
          if (header || length!=13) invalid();
          width=ByteBuffer.wrap(b,start,4).getInt(); height=ByteBuffer.wrap(b,start+4,4).getInt();
          bits=b[start+8]&255; color=b[start+9]&255; interlace=b[start+12]&255;
          if (width<1 || height<1 || width>8192 || height>8192 || (long)width*height>16_000_000
              || b[start+10]!=0 || b[start+11]!=0 || interlace>1) invalid();
          boolean valid = switch(color) {
            case 0 -> Set.of(1,2,4,8,16).contains(bits);
            case 2,4,6 -> bits==8 || bits==16;
            case 3 -> Set.of(1,2,4,8).contains(bits);
            default -> false;
          };
          if (!valid) invalid();
          header=true;
        }
        case "PLTE" -> {
          if (palette || data || length==0 || length%3!=0 || length>768 || color==0 || color==4) invalid();
          paletteEntries=length/3;
          if (color==3 && paletteEntries>(1<<bits)) invalid();
          palette=true;
        }
        case "IDAT" -> {
          if (dataEnded || (color==3 && !palette)) invalid();
          data=true; compressed.write(b,start,length);
        }
        case "IEND" -> { if (!data || length!=0) invalid(); end=true; }
        default -> {
          // Reject animation and compressed/text/profile metadata: not needed for screenshots.
          if (Character.isUpperCase(type.charAt(0)) || !Set.of("tRNS","sRGB","gAMA","cHRM","pHYs","sBIT","bKGD","tIME").contains(type)) invalid();
          if(!ancillary.add(type)) invalid();
          if (data && !type.equals("tIME")) invalid();
          if ((type.equals("sRGB") && (length!=1 || (b[start]&255)>3))
              || (type.equals("gAMA") && (length!=4 || ByteBuffer.wrap(b,start,4).getInt()==0))
              || (type.equals("cHRM") && length!=32)
              || (type.equals("pHYs") && (length!=9 || (b[start+8]&255)>1))
              || (type.equals("tIME") && length!=7)
              || (type.equals("bKGD") && (length!=(color==3?1:(color==0 || color==4?2:6)) || (color==3 && !palette)))
              || (type.equals("sBIT") && length!=switch(color) { case 0 -> 1; case 2,3 -> 3; case 4 -> 2; default -> 4; })) invalid();
          if(type.equals("sBIT")) for(int i=0;i<length;i++) if((b[start+i]&255)<1 || (b[start+i]&255)>(color==3?8:bits)) invalid();
          if (type.equals("tRNS") && ((color==3 && (!palette || length>paletteEntries || length==0))
              || (color==0 && length!=2) || (color==2 && length!=6) || color==4 || color==6)) invalid();
        }
      }
      pos+=length+12;
    }
    if (!end) invalid();
    int channels=switch(color) { case 0,3 -> 1; case 2 -> 3; case 4 -> 2; default -> 4; };
    validateInflation(compressed.toByteArray(),width,height,bits*channels,interlace);
    // Decoder fully consumes pixels, bounded to at most 16M pixels; disk cache is never used.
    try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(b))) {
      var readers=ImageIO.getImageReadersByFormatName("PNG");
      if (!readers.hasNext()) invalid();
      var reader=readers.next();
      try {
        reader.setInput(input,true,true);
        reader.addIIOReadWarningListener((source,warning) -> { throw new EvidenceFailure(422); });
        var image=reader.read(0);
        if (image==null || image.getWidth()!=width || image.getHeight()!=height) invalid();
        image.flush();
      } finally { reader.dispose(); }
    }
  }

  private static void validateInflation(byte[] compressed,int width,int height,int bpp,int interlace)
      throws DataFormatException {
    int[] xs=interlace==0 ? new int[]{0} : new int[]{0,4,0,2,0,1,0};
    int[] ys=interlace==0 ? new int[]{0} : new int[]{0,0,4,0,2,0,1};
    int[] dx=interlace==0 ? new int[]{1} : new int[]{8,8,4,4,2,2,1};
    int[] dy=interlace==0 ? new int[]{1} : new int[]{8,8,8,4,4,2,2};
    Inflater inflater=new Inflater();
    try {
      inflater.setInput(compressed);
      byte[] buffer=new byte[8192]; long total=0;
      for (int p=0;p<xs.length;p++) {
        int w=width<=xs[p]?0:(width-xs[p]+dx[p]-1)/dx[p];
        int h=height<=ys[p]?0:(height-ys[p]+dy[p]-1)/dy[p];
        if (w==0 || h==0) continue;
        int row=(w*bpp+7)/8;
        total+=(long)(row+1)*h;
        if (total>64L*1024*1024) invalid();
        for(int y=0;y<h;y++) {
          exact(inflater,buffer,1);
          if ((buffer[0]&255)>4) invalid();
          for(int remaining=row;remaining>0;) {
            int n=Math.min(buffer.length,remaining); exact(inflater,buffer,n); remaining-=n;
          }
        }
      }
      if (inflater.inflate(buffer)!=0 || !inflater.finished() || inflater.getRemaining()!=0) invalid();
    } finally { inflater.end(); }
  }
  private static void exact(Inflater inflater,byte[] b,int count) throws DataFormatException {
    int offset=0;
    while(offset<count) { int n=inflater.inflate(b,offset,count-offset); if(n==0) invalid(); offset+=n; }
  }
  private static void invalid() { throw new EvidenceFailure(422); }
}
