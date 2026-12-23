import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;

/** Conventional legacy Android density buckets. No compositing, white pad or extra mask. */
final class LauncherDensities {
    public static void main(String[] args)throws Exception{
        BufferedImage image=ImageIO.read(Path.of(args[0]).toFile());
        int[] sizes={48,72,96,144,192};int i=0;
        for(String key:new String[]{"mdpi","hdpi","xhdpi","xxhdpi","xxxhdpi"}){
            int size=sizes[i++];
            Path bucket=Files.createDirectories(Path.of(args[1],"mipmap-"+key));
            BufferedImage target=new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
            Graphics2D canvas=target.createGraphics();
            canvas.drawImage(image.getScaledInstance(size,size,Image.SCALE_AREA_AVERAGING),0,0,null);
            canvas.dispose();
            ImageIO.write(target,"png",bucket.resolve("ic_launcher.png").toFile());
        }
    }
}
