const fs=require('node:fs')
// Electron 44 on the proprietary NVIDIA X11 stack: initialize GBM before
// Chromium's GPU process restricts library discovery. Keep ANGLE auto-selection.
function configure(app){
 if(process.platform==='linux'&&process.env.DISPLAY&&process.env.XDG_SESSION_TYPE!=='wayland'&&
    fs.existsSync('/proc/driver/nvidia/version')&&fs.existsSync('/usr/lib/x86_64-linux-gnu/gbm/nvidia-drm_gbm.so')){
  app.commandLine.appendSwitch('enable-native-gpu-memory-buffers')
 }
}
async function check(app,BrowserWindow){
 const win=new BrowserWindow({show:false,width:800,height:600,webPreferences:{sandbox:true,contextIsolation:true,nodeIntegration:false,webSecurity:true,devTools:false,backgroundThrottling:false}})
 await win.loadURL('data:text/html,<canvas width="512" height="384"></canvas>')
 const info=await win.webContents.executeJavaScript('('+function(){
  const gl=document.querySelector('canvas').getContext('webgl2')
  if(!gl)return {}
  gl.clearColor(0,1,1,1)
  gl.clear(gl.COLOR_BUFFER_BIT)
  const rgba=new Uint8Array(4)
  gl.readPixels(12,24,1,1,gl.RGBA,gl.UNSIGNED_BYTE,rgba)
  const ext=gl.getExtension('WEBGL_debug_renderer_info')
  return {GL_VENDOR:ext&&gl.getParameter(ext.UNMASKED_VENDOR_WEBGL),GL_RENDERER:ext&&gl.getParameter(ext.UNMASKED_RENDERER_WEBGL),
   readback:rgba[0]===0&&rgba[1]===255&&rgba[2]===255&&rgba[3]===255}
 }.toString()+')()')
 const status=app.getGPUFeatureStatus()
 const device=(await app.getGPUInfo('complete')).gpuDevice?.find(d=>d.active)
 const hardware=Boolean(info.readback&&info.GL_RENDERER&&!/swiftshader|llvmpipe|softpipe|software/i.test(info.GL_RENDERER)&&
   status.gpu_compositing==='enabled'&&status.webgl==='enabled'&&status.rasterization==='enabled')
 console.log(JSON.stringify({...info,driver:device?.driverVersion,features:status,hardware}))
 app.exit(hardware?0:1)
}
module.exports={configure,check}
