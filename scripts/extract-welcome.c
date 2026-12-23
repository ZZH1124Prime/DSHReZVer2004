/* Cut the owner's desktop-only RGBA welcome mark. Keep only the connected
 * stone silhouette and its one-pixel antialiased boundary, without recoloring. */
#include <png.h>
#include <stdlib.h>
#include <stdio.h>
#include <string.h>
#define N 1254
#define PIX (N*N)
static unsigned char image[PIX][4], keep[PIX];
static int queue[PIX];
int main(int argc,char **argv){
 png_image im={0},crop={0};im.version=crop.version=PNG_IMAGE_VERSION;
 if(argc!=3||!png_image_begin_read_from_file(&im,argv[1])||im.width!=N||im.height!=N)return 1;
 im.format=crop.format=PNG_FORMAT_RGBA;
 if(!png_image_finish_read(&im,NULL,image,0,NULL))return 1;
 int a=0,b=1,left=N,right=0,top=N,bottom=0;
 queue[0]=(N/3)*N+N/2;
 if(image[queue[0]][3]<128)return 1;
 keep[queue[0]]=1;
 while(a<b){
  int i=queue[a++],x=i%N,y=i/N;
  if(x<left)left=x;
  if(x>right)right=x;
  if(y<top)top=y;
  if(y>bottom)bottom=y;
  if(!x||!y||x==N-1||y==N-1)return 1;
  for(int j=-1;j<=1;j++)for(int k=-1;k<=1;k++){
   int n=i+j*N+k;
   if(!keep[n]&&image[n][3]>=105){queue[b++]=n;keep[n]=1;}
  }
 }
 for(int q=0;q<b;q++)for(int j=-1;j<=1;j++)for(int k=-1;k<=1;k++)keep[queue[q]+j*N+k]=1;
 for(int i=0;i<PIX;i++)if(!keep[i])memset(image[i],0,4);
 int size=(right-left>bottom-top?right-left:bottom-top)+41;
 int x=(left+right-size)/2,y=(top+bottom-size)/2;
 if(x<0||y<0||x+size>N||y+size>N)return 1;
 printf("retained %d pixels, crop x=%d y=%d size=%d\n",b,x,y,size);
 crop.width=crop.height=size;
 return !png_image_write_to_file(&crop,argv[2],0,image[y*N+x],4*N,NULL);
}
