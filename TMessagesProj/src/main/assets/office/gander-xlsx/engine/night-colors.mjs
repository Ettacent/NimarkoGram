/* Gander night-colour matrix adaptation, MIT, Copyright (c) 2026 Arjun Maniyani.
 * mokshablr/gander@4e60c1ea460d871012576e7e330e585efd7514ec
 * viewer/docx-night.js VW_NIGHT_MATRIX/vwNightColour. Full GANDER_LICENSE.txt.
 * Local modifications Copyright (C) 2026 Ettacent.
 */
const fullHex=value=>value.length===4?value.slice(1).split('').map(c=>c+c).join(''):value.slice(1);
export function nightColor(value){
    if(!/^#[\da-f]{3}(?:[\da-f]{3})?$/i.test(value))throw Error('validated hex required');
    const hex=fullHex(value);
    const rgb=[0,2,4].map(i=>parseInt(hex.slice(i,i+2),16));
    if(Math.max(...rgb)-Math.min(...rgb)<=8){if(Math.max(...rgb)<=64)return 'var(--office-ink)';if(Math.min(...rgb)>=240)return 'var(--office-paper)';}
    return '#'+[[.574,-1.430,-.144],[-.426,-.430,-.144],[-.426,-1.430,.856]].map(row=>
        Math.round(Math.max(0,Math.min(255,255+row.reduce((sum,n,i)=>sum+n*rgb[i],0)))).toString(16).padStart(2,'0')).join('');
}
export function prepareNightTokens(td,tokens){
    const properties=[];
    for(const [key,value]of Object.entries(tokens)){
        if(key==='color'||key==='background'){
            td.style.setProperty('--office-night-'+key,nightColor(value));properties.push(key);
        }else if(/^border(?:-(?:top|right|bottom|left))?$/.test(key)&&value!=='0'){
            td.style.setProperty('--office-night-'+key,value.replace(/#[\da-f]+$/i,nightColor));properties.push(key);
        }
    }
    if(tokens.background||tokens.color){
        const fill=tokens.background?nightColor(tokens.background):'var(--office-paper)',ink=tokens.color?nightColor(tokens.color):'var(--office-ink)';
        const same=ink===fill&&tokens.color&&tokens.background&&fullHex(tokens.color).toLowerCase()===fullHex(tokens.background).toLowerCase();
        const paired=same?ink:nightInkForFill(ink,fill);
        if(paired!==ink){td.style.setProperty('--office-night-color',paired);if(!properties.includes('color'))properties.push('color');}
    }
    if(properties.length)td.setAttribute('data-office-night',properties.join(' '));
}

const pairs=new Map();
let nightRoot,nightPaper,nightInk;
function refreshPair(pair){
    if(!nightRoot)return;
    const background=pair.onInk?nightInk:nightPaper;
    const color=nightInkForFill(pair.ink,background,true);
    if(pair.current!==color){
        nightRoot.style.setProperty(pair.name,color);
        pair.current=color;
    }
}
export function setNightPalette(root,paper,ink){
    if(nightRoot===root&&nightPaper===paper&&nightInk===ink)return;
    nightRoot=root;nightPaper=paper;nightInk=ink;
    for(const pair of pairs.values())refreshPair(pair);
}

export function nightInkForFill(ink,fill,adjust=false){
    if(fill==='var(--office-paper)'||fill==='var(--office-ink)'){
        const onInk=fill==='var(--office-ink)';
        const fallback=onInk?'var(--office-paper)':'var(--office-ink)';
        if(!/^#[\da-f]{6}$/i.test(ink))return fallback;
        const key=ink+fill;
        let pair=pairs.get(key);
        if(!pair){
            if(pairs.size>=4096)return fallback;
            pair={name:'--office-pair-'+pairs.size,ink,onInk};
            pairs.set(key,pair);
            refreshPair(pair);
        }
        return 'var('+pair.name+','+fallback+')';
    }
    if(!/^#[\da-f]{6}$/i.test(fill))return ink;
    const light=value=>[1,3,5].map(i=>parseInt(value.slice(i,i+2),16)/255)
        .map(v=>v<=.04045?v/12.92:((v+.055)/1.055)**2.4)
        .reduce((sum,v,i)=>sum+v*[.2126,.7152,.0722][i],0);
    const b=light(fill);
    if(/^#[\da-f]{6}$/i.test(ink)){
        const a=light(ink);if((Math.max(a,b)+.05)/(Math.min(a,b)+.05)>=4.5)return ink;
        const target=(b+.05)/.05>=1.05/(b+.05)?0:255;
        if(adjust)for(let step=1;step<20;step++){
            const mixed=ink.replace(/[\da-f]{2}/gi,hex=>Math.round((parseInt(hex,16)*(20-step)+target*step)/20).toString(16).padStart(2,'0'));
            const v=light(mixed);
            if((Math.max(v,b)+.05)/(Math.min(v,b)+.05)>=4.5)return mixed;
        }
    }else if(!['var(--office-ink)','var(--office-paper)'].includes(ink))return ink;
    return (b+.05)/.05>=1.05/(b+.05)?'#000000':'#ffffff';
}
