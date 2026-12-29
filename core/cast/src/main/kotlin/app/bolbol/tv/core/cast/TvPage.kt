package app.bolbol.tv.core.cast

/**
 * The page a TV's browser shows. Written for old engines (LG webOS 3 is Chrome 38): no arrow functions, `let`, `fetch`
 * or modules, no web fonts, one file. The remote's OK toggles play/pause, left/right seek 10 s.
 */
internal object TvPage {
    val HTML = """<!DOCTYPE html>
<html lang="fa" dir="rtl"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="no-referrer"><title>mei_tv</title><style>
html,body{margin:0;height:100%;background:#0b0d12;color:#f2f4f8;font-family:Vazirmatn,Tahoma,Arial,sans-serif;overflow:hidden}
video{position:absolute;top:0;left:0;width:100%;height:100%;background:#000}
#sub{position:absolute;left:6%;right:6%;bottom:8%;text-align:center;direction:rtl;font-weight:bold;font-size:4.6vw;line-height:1.45;white-space:pre-line;unicode-bidi:plaintext;pointer-events:none}
#sub span{padding:0 .3em}
#msg{position:absolute;top:0;left:0;right:0;bottom:0;background:#0b0d12;text-align:center;padding-top:30vh;font-size:3vw;line-height:1.8}
#msg b{color:#ffc93c;font-size:5vw;display:block}
#go{display:none;margin:3vh auto 0;font:inherit;font-weight:bold;background:#ffc93c;color:#14161c;border:0;border-radius:1vw;padding:1vh 4vw;outline:4px solid #fff}
#bar{position:absolute;top:0;left:0;right:0;padding:3vh 4vw;font-size:2.4vw;background:rgba(0,0,0,.55);display:none}
</style></head><body>
<video id="v" playsinline></video><div id="sub"></div><div id="bar"></div>
<div id="msg"><b>mei_tv</b><span id="t">در حال اتصال به گوشی…</span><br><button id="go">پخش</button></div>
<script>
(function(){
var v=document.getElementById('v'),sub=document.getElementById('sub'),msg=document.getElementById('msg'),t=document.getElementById('t'),go=document.getElementById('go'),bar=document.getElementById('bar');
var ver=0,cv=0,ack=0,cues=[],srcs=[],si=0,start=0,st='idle',last='',fails=0,barTimer=0,style={};
function show(text,button){t.textContent=text;go.style.display=button?'block':'none';msg.style.display='block';if(button)go.focus();}
function hide(){msg.style.display='none';}
function banner(){bar.style.display='block';clearTimeout(barTimer);barTimer=setTimeout(function(){bar.style.display='none';},4000);}
function play(){var p;try{p=v.play();}catch(e){}if(p&&p['catch'])p['catch'](function(e){if(e&&e.name==='NotAllowedError'){st='paused';show('برای شروع، دکمهٔ OK کنترل تلویزیون را بزنید',true);}});}
function open(i){si=i;v.src=srcs[i];v.load();play();}
function seek(ms){try{v.currentTime=Math.max(0,ms/1000);}catch(e){}}
function draw(){
 var ms=v.currentTime*1000,out=[],lo=0,hi=cues.length-1,k=-1,m;
 while(lo<=hi){m=(lo+hi)>>1;if(cues[m][0]<=ms){k=m;lo=m+1;}else hi=m-1;}
 for(m=Math.max(0,k-4);m<=k;m++)if(cues[m][1]>ms)out.push(cues[m][2]);
 var s=style.on===0?'':out.join('\n');if(s===last)return;last=s;
 sub.innerHTML='';if(s){var e=document.createElement('span');e.textContent=s;e.style.cssText=(style.css||'');sub.appendChild(e);}
}
v.addEventListener('loadedmetadata',function(){if(start>0)seek(start);});
v.addEventListener('playing',function(){st='playing';start=0;hide();});
v.addEventListener('pause',function(){if(!v.ended)st='paused';banner();});
v.addEventListener('waiting',function(){if(st!=='paused')st='buffering';});
v.addEventListener('timeupdate',draw);v.addEventListener('seeked',draw);
v.addEventListener('ended',function(){st='ended';show('پایان');});
v.addEventListener('error',function(){if(!v.src)return;if(v.currentTime>0)start=v.currentTime*1000;if(si+1<srcs.length)open(si+1);else{st='error';show('این تلویزیون نتوانست فیلم را پخش کند');}});
setInterval(draw,200);
function apply(r){
 if(r.style){style=r.style;sub.style.fontSize=(4.6*(style.scale||1))+'vw';sub.style.bottom=(style.bottom||8)+'%';last='?';}
 if(r.cues){cues=r.cues;}
 if(r.cv)cv=r.cv;
 if(r.src){ver=r.v;srcs=r.src;start=r.start||0;st='buffering';bar.textContent=r.title+(r.line?' · '+r.line:'');show('در حال بارگذاری…');open(0);banner();}
 var c=r.cmd||[],i;for(i=0;i<c.length;i++){if(c[i].n<=ack)continue;ack=c[i].n;
  if(c[i].op==='play')play();else if(c[i].op==='pause')v.pause();else if(c[i].op==='seek'){start=0;seek(c[i].t);banner();}}
}
function poll(){
 var x=new XMLHttpRequest(),d=v.duration;
 x.open('GET','/s?v='+ver+'&cv='+cv+'&a='+ack+'&st='+st+'&p='+Math.round(start>0?start:v.currentTime*1000)+'&d='+(d>0&&d<1e6?Math.round(d*1000):0));
 x.timeout=5000;
 x.onload=function(){if(x.status!==200)return bad();fails=0;try{apply(JSON.parse(x.responseText));}catch(e){}setTimeout(poll,ack?700:900);};
 x.onerror=x.ontimeout=bad;x.send();
}
function bad(){fails++;if(fails===4&&(v.paused||!v.src))show('ارتباط با گوشی قطع شد. «mei_tv» را روی گوشی باز کنید.');setTimeout(poll,1500);}
go.onclick=function(){hide();play();};
document.addEventListener('keydown',function(e){var k=e.keyCode;if(!v.src||msg.style.display!=='none')return;
 if(k===13||k===32||k===415||k===19||k===10252){if(v.paused&&k!==19)play();else v.pause();e.preventDefault();}
 else if(k===37||k===412){seek(v.currentTime*1000-10000);banner();}else if(k===39||k===417){seek(v.currentTime*1000+10000);banner();}});
poll();
})();
</script></body></html>"""
}
