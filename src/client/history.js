// Injected into the locked rc.4 workspace renderer. Row identity, the search
// renderer and the native session components stay with the upstream client.
function rezDays(rows,scope,choices,reveal){
  const days=new Map(),out=[]
  let remaining=50
  for(const node of rows){
    if(node.blank||node.pinned){out.push(node);continue}
    const d=new Date(node.updatedAt)
    const day=node.updatedAt>0&&Number.isFinite(+d)?[d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-'):'—'
    if(!days.has(day))days.set(day,[])
    days.get(day).push(node)
  }
  for(const day of [...days.keys()].sort((a,b)=>a==='—'?1:b==='—'?-1:b.localeCompare(a))){
    const batch=days.get(day),key='day:'+scope+':'+day
    batch.sort((a,b)=>b.updatedAt-a.updatedAt)
    const show=batch.some(row=>reveal!==undefined&&row.id===reveal)||choices.get(key)
    const count=show===true?batch.length:show===false?0:Math.min(remaining,batch.length)
    out.push({rezDay:day,key,count,total:batch.length})
    for(let i=0;i<count;i++)out.push(batch[i])
    remaining=Math.max(0,remaining-batch.length)
  }
  return out
}
function useRezDays(){
  const [choices,change]=react.useState(()=>new Map())
  react.useEffect(()=>{
    let zone=Intl.DateTimeFormat().resolvedOptions().timeZone
    const check=()=>{
      const next=Intl.DateTimeFormat().resolvedOptions().timeZone
      if(zone!==next){zone=next;change(new Map())}
    }
    window.addEventListener('focus',check)
    return ()=>window.removeEventListener('focus',check)
  },[])
  function header(row){
    const expanded=row.count===row.total
    const label=row.rezDay+'   '+(row.count&&!expanded?row.count+'/':'')+row.total
    return react_jsx_runtime.jsx('button',{
      type:'button','data-rez-day':row.rezDay,'data-row-key':row.key,'aria-expanded':expanded,
      style:{display:'flex',alignItems:'center',gap:6,width:'100%',minHeight:29,
             padding:'4px 12px',color:'inherit',opacity:.8,fontSize:'12px',fontWeight:500,
             background:'transparent',border:0,cursor:'pointer',whiteSpace:'nowrap'},
      onClick:()=>change(old=>new Map(old).set(row.key,!expanded)),
      children:[expanded?'▾':'▸',label]
    },row.key)
  }
  return {choices,header}
}
