// Local assets only. GNOME renders the actual StatusNotifier popup surface.
const path=require('node:path')
const fs=require('node:fs')
const dir=path.join(__dirname,'../ui-theme')
const brand=path.join(__dirname,'../brand')
const appIcon=path.join(__dirname,'app.png')
function trayImage(image){
 const icon=image.createFromPath(path.join(brand,'tray-24.png'))
 if(icon.isEmpty())throw new Error('Missing tray artwork')
 icon.addRepresentation({scaleFactor:2,buffer:fs.readFileSync(path.join(brand,'tray-48.png'))})
 return icon
}
const themed=fs.existsSync(path.join(dir,'manifest.json'))
const data=themed?require(path.join(dir,'manifest.json')):null
const palette=dark=>data?.[dark?'dark':'palette']
function menu(Menu,image,handlers,name){
 const item=(key,label,click)=>{
  const icon=key==='open'?image.createFromPath(path.join(brand,'app-16.png')):themed?image.createFromPath(path.join(dir,key+'.png')):null
  return {label,click,...(icon&&!icon.isEmpty()?{icon}:{})}
 }
 return Menu.buildFromTemplate([
   item('open','显示界面',handlers.restore),
   item('globe','模型直连',handlers.direct),
   item('remote-connection','手机连接',handlers.phone),
   item('terminal','打开 CLI',handlers.cli),
   {type:'separator'},
   item('power','退出',handlers.quit)
 ])
}
function failure(name){
 const emblem='<img width="40" height="40" alt="" src="data:image/png;base64,'+fs.readFileSync(path.join(brand,'app-48.png')).toString('base64')+'">'
 const css=themed?fs.readFileSync(path.join(dir,'theme.css'),'utf8'):
 'body{font:16px system-ui;color:#262a30;padding:10vh 9vw}div{margin:24px 0}a{color:#245ccc;margin-right:24px}'
 return '<!doctype html><html lang="zh"'+(themed?' data-rez-theme="stone"':'')+'><head><meta charset="utf-8"><style>'+css+'</style></head><body class="rez-failure">'+emblem+'<h2>'+name+'</h2><div role="alert">未能加载本机工作区</div><a href="rez:retry">重新连接</a><a href="rez:browser">浏览器打开</a><a href="rez:direct">模型直连</a><a href="rez:phone">手机连接</a><a href="rez:cli">打开 CLI</a></body></html>'
}
module.exports={palette,menu,failure,trayImage,appIcon}
