package com.axity.testevidence.service.evidence;

import java.io.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.zip.CRC32;
import java.nio.ByteBuffer;

final class PngFixture {
  static byte[] png() throws IOException {
    var image=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);
    image.setRGB(0,0,0xff44aa22);
    var output=new ByteArrayOutputStream(); ImageIO.write(image,"PNG",output); return output.toByteArray();
  }
  static void crc(byte[] b,int position) {
    int length=ByteBuffer.wrap(b,position,4).getInt();
    var crc=new CRC32(); crc.update(b,position+4,length+4);
    ByteBuffer.wrap(b,position+8+length,4).putInt((int)crc.getValue());
  }
}
