// Linux storage boundary. Keep uid, modes, file and directory synchronization
// out of the shared session and authorization rules.
import fs from 'node:fs'
import path from 'node:path'
import {randomUUID} from 'node:crypto'

export function syncPath(file){
  const fd=fs.openSync(file,'r')
  try{fs.fsyncSync(fd)}finally{fs.closeSync(fd)}
}
export function readPrivate(file,limit=1048575){
  const fd=fs.openSync(file,fs.constants.O_RDONLY|fs.constants.O_NOFOLLOW|fs.constants.O_NONBLOCK)
  try{
    const st=fs.fstatSync(fd)
    if(!st.isFile()||st.uid!==process.getuid()||(st.mode&0o077)||st.size>limit)
      throw new Error('Private file unavailable')
    return fs.readFileSync(fd)
  }finally{fs.closeSync(fd)}
}
// Password rotation switches the live policy synchronously at rename, even
// if the subsequent parent sync fails. An initial host id must never replace one.
export function publish(file,text,committed){
  const temp=file+'.'+randomUUID()
  const fd=fs.openSync(temp,'wx',0o600)
  let renamed=false
  try{
    try{fs.writeFileSync(fd,text);fs.fsyncSync(fd)}
    finally{fs.closeSync(fd)}
    if(committed){
      fs.renameSync(temp,file)
      renamed=true
      committed()
    }else{
      try{fs.linkSync(temp,file)}catch(e){if(e.code!=='EEXIST')throw e}
    }
  }finally{
    if(!renamed)fs.unlinkSync(temp)
  }
  syncPath(path.dirname(file))
}
