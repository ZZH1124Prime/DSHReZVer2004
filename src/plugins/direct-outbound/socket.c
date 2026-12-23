// Linux / Node-API. Only a newly created TCP socket is affected.
#include <node_api.h>
#include <errno.h>
#include <net/if.h>
#include <sys/socket.h>
#include <poll.h>
#include <arpa/inet.h>
#include <string.h>
#include <unistd.h>
#include <stdlib.h>
typedef struct {
  napi_async_work work;
  napi_deferred promise;
  char iface[IFNAMSIZ];
  struct sockaddr_in addr;
  int fd, error;
} dial_t;

static void dial(napi_env env, void *opaque) {
  (void)env;
  dial_t *op = opaque;
  int fd = socket(AF_INET, SOCK_STREAM|SOCK_CLOEXEC|SOCK_NONBLOCK, 0);
  if(fd<0) goto error;
  if(setsockopt(fd,SOL_SOCKET,SO_BINDTODEVICE,op->iface,strlen(op->iface)+1)) goto error;
  char iface[IFNAMSIZ]={0}; socklen_t size=sizeof(iface);
  if(getsockopt(fd,SOL_SOCKET,SO_BINDTODEVICE,iface,&size)) goto error;
  if(strcmp(iface,op->iface)!=0) {errno=ENODEV; goto error;}
  if(connect(fd,(struct sockaddr *)&op->addr,sizeof(op->addr))!=0) {
    if(errno!=EINPROGRESS) goto error;
    struct pollfd p={fd,POLLOUT,0};
    int n=poll(&p,1,8000);
    if(n<0) goto error;
    if(n==0){errno=ETIMEDOUT; goto error;}
    int status=0;
    size=sizeof(status);
    if(getsockopt(fd,SOL_SOCKET,SO_ERROR,&status,&size)) goto error;
    if(status){errno=status;goto error;}
  }
  op->fd=fd;
  return;
error:
  op->error=errno;
  if(fd>=0) close(fd);
}
static void done(napi_env env,napi_status status,void *opaque){
  dial_t *op=opaque;
  napi_value val;
  if(status!=napi_ok || op->fd<0) {
    if(op->fd>=0) close(op->fd);
    napi_value msg;
    napi_create_string_utf8(env,strerror(op->error?op->error:ECANCELED),NAPI_AUTO_LENGTH,&msg);
    napi_create_error(env,NULL,msg,&val);
    napi_reject_deferred(env,op->promise,val);
  } else {
    napi_create_int32(env,op->fd,&val);
    napi_resolve_deferred(env,op->promise,val);
  }
  napi_delete_async_work(env,op->work);
  free(op);
}
static napi_value connect_bound(napi_env env,napi_callback_info info){
  size_t n=3,l=0;
  napi_value a[3],promise,label;
  char addr[INET_ADDRSTRLEN]={0};
  int port=0;
  dial_t *op=calloc(1,sizeof(*op));
  if(!op){napi_throw_error(env,NULL,"allocation failure");return NULL;}
  op->fd=-1;
  if(napi_get_cb_info(env,info,&n,a,NULL,NULL)!=napi_ok || n!=3 ||
    napi_get_value_string_utf8(env,a[0],NULL,0,&l)!=napi_ok || l==0 || l>=IFNAMSIZ ||
    napi_get_value_string_utf8(env,a[0],op->iface,sizeof(op->iface),NULL)!=napi_ok ||
    napi_get_value_string_utf8(env,a[1],NULL,0,&l)!=napi_ok || l>=sizeof(addr) ||
    napi_get_value_string_utf8(env,a[1],addr,sizeof(addr),NULL)!=napi_ok ||
    inet_pton(AF_INET,addr,&op->addr.sin_addr)!=1 ||
    napi_get_value_int32(env,a[2],&port)!=napi_ok || port<1 || port>65535) {
    free(op);napi_throw_type_error(env,NULL,"interface, IPv4 and port required");return NULL;
  }
  op->addr.sin_family=AF_INET; op->addr.sin_port=htons(port);
  if(napi_create_promise(env,&op->promise,&promise)!=napi_ok ||
     napi_create_string_utf8(env,"dshrez.direct",NAPI_AUTO_LENGTH,&label)!=napi_ok ||
     napi_create_async_work(env,NULL,label,dial,done,op,&op->work)!=napi_ok ||
     napi_queue_async_work(env,op->work)!=napi_ok) {
    if(op->work)napi_delete_async_work(env,op->work);
    free(op);napi_throw_error(env,NULL,"unable to queue connection");return NULL;
  }
  return promise;
}
static napi_value init(napi_env env,napi_value exports){
  napi_value fn; napi_create_function(env,"connectBound",NAPI_AUTO_LENGTH,connect_bound,NULL,&fn);
  napi_set_named_property(env,exports,"connectBound",fn);return exports;
}
NAPI_MODULE(NODE_GYP_MODULE_NAME,init)
