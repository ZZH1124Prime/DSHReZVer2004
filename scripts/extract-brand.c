/* Optional, one-time extraction. Package builds only need the packaged RGBA masters.
 * The matte only clips the external frame. No glyph, texture or tint changes. */
#include <png.h>
#include <stdlib.h>
#include <stdio.h>
#include <math.h>
#include <string.h>
static int extract(const char *source, const char *dest, int tray) {
    png_image input = {0}, output = {0};
    input.version = output.version = PNG_IMAGE_VERSION;
    if (!png_image_begin_read_from_file(&input,source)) return 1;
    if (input.width!=1536 || input.height!=1024) return 1;
    input.format = output.format = PNG_FORMAT_RGBA;
    const int side=680;
    output.width=output.height=side;
    unsigned char *rgba=malloc(PNG_IMAGE_SIZE(input)),*out=calloc(PNG_IMAGE_SIZE(output),1);
    if (!rgba || !out || !png_image_finish_read(&input,NULL,rgba,0,NULL)) return 1;
    // 1536 x 1024 approved two-up image. Preserve unmodified RGB values.
    const int ox = tray ? 782 : 75, oy = 173;
    const double cx=340, cy=340, halfx=319, halfy=318, radius=159;
    int outside=0,holes=0;
    for (int y=0;y<side;y++) for (int x=0;x<side;x++) {
        double dx=fmax(fabs(x+.5-cx)-halfx+radius,0);
        double dy=fmax(fabs(y+.5-cy)-halfy+radius,0);
        int alpha=(int)round(255*fmin(1,fmax(0,radius+.5-hypot(dx,dy))));
        const unsigned char *src=rgba+4*((y+oy)*input.width+(x+ox));
        unsigned char *dst=out+4*(y*side+x);
        if (alpha==0 && src[3])outside++;
        if (alpha==255 && src[3]==0)holes++;
        if (alpha && src[3]) memcpy(dst,src,3);
        dst[3]=alpha<src[3]?alpha:src[3];
    }
    printf("size %d, clipped outer pixels %d, transparent holes %d\n",side,outside,holes);
    int ok=png_image_write_to_file(&output,dest,0,out,0,NULL);
    free(out);free(rgba);
    return !ok;
}
int main(int argc,char **argv) {
    if (argc==3) {
        png_image img={0},crop={0};
        img.version=crop.version=PNG_IMAGE_VERSION;
        if (!png_image_begin_read_from_file(&img,argv[1]) || img.width!=1312 || img.height!=1199) return 1;
        img.format=crop.format=PNG_FORMAT_RGBA;
        unsigned char *buf=malloc(PNG_IMAGE_SIZE(img));
        if (!buf || !png_image_finish_read(&img,NULL,buf,0,NULL)) return 1;
        crop.width=crop.height=960;
        int ok=png_image_write_to_file(&crop,argv[2],0,buf+4*(108*1312+172),4*1312,NULL);
        free(buf);
        return !ok;
    }
    if (argc!=4) return 2;
    return extract(argv[1],argv[2],0)||extract(argv[1],argv[3],1);
}
