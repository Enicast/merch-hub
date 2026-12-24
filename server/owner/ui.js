"use strict";
const UI=(()=>{
    const paths={
        home:"M3 10l9-7 9 7v10H15v-7H9v7H3z", more:"M4 12h.2M12 12h.2M20 12h.2",
        products:"M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z",
        shelves:"M3 9h18M3 20h18M5 9V4h5v5M14 9V3h5v6M6 20v-7h12v7M3 9v12M21 9v12",
        markets:"M2 10l3-7h14l3 7q-2 5-5 1-3 4-5 0-3 4-5 0-3 4-5-1M5 13v8h14v-8M10 21v-6h4v6",
        back:"M15 5l-7 7 7 7",right:"M9 5l7 7-7 7",plus:"M12 4v16M4 12h16",close:"M6 6l12 12M6 18L18 6",
        bag:"M5 8h14l2 13H3zM8 10V6a4 4 0 0 1 8 0v4",
        box:"M3 7l9-5 9 5v10l-9 5-9-5zM3 7l9 5 9-5M12 12v10M8 4l9 5",
        chart:"M4 20v-5M11 20V9M18 20V4",down:"M12 3v13M6 10l6 6 6-6M3 16v5h18v-5",
        team:"M2 20a7 7 0 0 1 14 0M9 3a4 4 0 1 0 .1 0M16 4a3.5 3.5 0 0 1 0 7M17 14q5 1 5 6",
        clock:"M12 3a9 9 0 1 0 .1 0M12 7v5l4 2",edit:"M4 16L17 3l4 4L8 20l-5 1zM14 6l4 4",
        check:"M4 13l5 5L20 6",cloud:"M7 18H6a4 4 0 1 1 0-8 6 6 0 0 1 12 0 4 4 0 1 1 0 8h-1M12 21V12M9 15l3-3 3 3",
        star:"M12 2l3 6 7 1-5 5 1 7-6-3-6 3 1-7-5-5 7-1z",history:"M3 4v6h6M3 10a9 9 0 1 1 2 8M12 7v5l4 2",
        card:"M3 5h18v14H3zM3 9h18M6 15h4",settings:"M4 6h16M4 12h16M4 18h16M8 4v4M16 10v4M11 16v4",
        archive:"M3 4h18v5H3zM5 9v11h14V9M10 13h4",copy:"M8 8h12v13H8zM15 5V3H4v13h1"
    };
    const icon=k=>'<svg aria-hidden="true" viewBox="0 0 24 24" class="i '+k+'"><path d="'+paths[k]+'"/></svg>';
    const el=id=>document.getElementById(id);
    const esc=x=>String(x??"").replaceAll("&","&amp;").replaceAll("<","&lt;").replaceAll(">","&gt;")
        .replaceAll('"',"&quot;").replaceAll("'","&#39;");
    const cash=n=>new Intl.NumberFormat("ru-RU",{maximumFractionDigits:2}).format((n||0)/100)+" ₽";
    const day=value=>value?new Date(typeof value==="number"?value:value+"T12:00:00").toLocaleDateString("ru-RU",{day:"numeric",month:"short",year:"numeric"}):"Без даты";
    const clock=time=>new Date(time).toLocaleTimeString("ru-RU",{hour:"2-digit",minute:"2-digit"});
    const act=(action,key="",extra="")=>' data-act="'+esc(action)+'" data-k="'+esc(key)+'" data-x="'+esc(extra)+'"';
    const button=(label,a,k="",cls="",x="")=>'<button type="button" class="'+cls+'"'+act(a,k,x)+'>'+label+'</button>';
    const round=(title,k,a,key="")=>'<button type="button" class="round" aria-label="'+esc(title)+'"'+act(a,key)+'>'+icon(k)+'</button>';
    const line=(name,value)=>'<div class="line"><span>'+esc(name)+'</span><b>'+esc(value)+'</b></div>';
    const note=t=>'<p class="note">'+esc(t)+'</p>';
    const section=(title,tail="")=>'<div class="between"><h2>'+esc(title)+'</h2>'+tail+'</div>';
    const box=body=>'<section>'+body+'</section>';
    const row=(k,name,hint,a,key="",x="")=>button('<span class="badge">'+icon(k)+'</span><span class="grow"><b>'+esc(name)+'</b>'+
        (hint?'<small>'+esc(hint)+'</small>':"")+'</span>'+icon("right"),a,key,"row",x);
    const field=(title,name,value="",type="text",attr="")=>'<label>'+esc(title)+'<input name="'+esc(name)+'" type="'+type+'" value="'+esc(value)+'" '+attr+'></label>';
    const amount=(title,name,value="",required=false)=>field(title,name,value,"text",'inputmode="decimal" maxlength="14" placeholder="0" '+(required?"required":""));
    const mark=(title,name,yes)=>'<label class="tick"><input type="checkbox" name="'+esc(name)+'" '+(yes?"checked":"")+'>'+esc(title)+'</label>';
    const select=(title,name,opts,val)=>'<label>'+esc(title)+'<select name="'+name+'">'+opts.map(([k,t])=>'<option value="'+esc(k)+'" '+(k===val?"selected":"")+'>'+esc(t)+'</option>').join("")+'</select></label>';
    const grid=parts=>'<div class="grid">'+parts.join("")+'</div>';
    const pair=(a,b)=>'<div class="pair">'+a+b+'</div>';
    const chip=(label,a,key,on)=>button(esc(label),a,key,"chip"+(on?" active":""));
    const chips=body=>'<div class="chips">'+body+'</div>';
    const photo=(p,mini=false)=>{
        const src=Vault.photo(p.id);
        return '<span class="photo'+(mini?' mini':'')+'">'+(src?'<img alt="" src="'+esc(src)+'">':icon("bag"))+'</span>';
    };
    const head=(title,back="",actions="")=>'<header>'+(back?round("Назад","back",back):'<img alt="" src="./icon.png" width="36" height="36">')+
        '<h1>'+esc(title)+'</h1>'+actions+'</header>';
    const cta=(label,a,k="")=>button(label,a,k,"primary full");
    const link=(text,a,k="",x="")=>button(esc(text),a,k,"link",x);
    const helper='<a class="button full" href="../helper/">Войти помощником</a>';
    const stats=entries=>'<div class="stats">'+entries.map(([key,val])=>'<div><small>'+esc(key)+'</small><strong>'+esc(val)+'</strong></div>').join("")+'</div>';
    let submit,toastTimer;
    function toast(message) {
        const node=el("toast");
        node.textContent=message;
        const parent=el("sheet").open?el("sheet"):document.body;
        parent.append(node);node.hidden=false;
        clearTimeout(toastTimer);
        toastTimer=setTimeout(()=>{node.hidden=true;},3900);
    }
    function hide(){document.body.append(el("toast"));el("sheet").close();submit=null;}
    function modal(title,body,save,label="Сохранить") {
        if(el("sheet").inert)return;
        const node=el("sheet");
        document.body.append(el("toast"));el("toast").hidden=true;
        submit=save;
        node.innerHTML='<form id="form"><header><h2 id="modal-title">'+esc(title)+'</h2>'+round("Закрыть","close","dismiss")+
            '</header><div class="inner">'+body+'</div>'+(save?'<footer><button type="submit" class="primary full">'+esc(label)+'</button></footer>':"")+'</form>';
        if(!node.open)node.showModal();
        node.querySelector(".inner").scrollTop=0;
        node.querySelector("header button").focus({preventScroll:true});
    }
    function download(name,blob) {
        if(el("sheet").inert)return;
        const a=document.createElement("a");
        a.href=URL.createObjectURL(blob);a.download=name;
        document.body.append(a);a.click();a.remove();
        setTimeout(()=>URL.revokeObjectURL(a.href),60000);
    }
    const formData=()=>Object.fromEntries(new FormData(el("form")));
    return {el,icon,esc,cash,day,clock,act,button,round,line,note,section,box,row,field,amount,mark,select,
        grid,pair,chip,chips,photo,head,cta,link,helper,stats,toast,hide,modal,download,formData,get submit(){return submit;}};
})();
