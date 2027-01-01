const {chromium}=require('playwright')
const assert=require('node:assert/strict')
const {pathToFileURL}=require('node:url')
const path=require('node:path')
const out=__dirname, key='borrowed-sea.local.v1'
;(async()=>{
const b=await chromium.launch({headless:true,executablePath:process.env.CHROME_BIN,args:['--disable-webgl']})
try{
const p=await b.newPage({offline:true,viewport:{width:1200,height:800},reducedMotion:'reduce'})
p.setDefaultTimeout(8000)
p.on('pageerror',e=>console.log(e.message))
await p.goto(pathToFileURL(path.resolve('The Borrowed Sea.html')).href)
const read=()=>p.evaluate(k=>JSON.parse(localStorage.getItem(k)),key)
const click=async k=>p.locator('[data-do="'+k+'"]').first().click()
await p.evaluate(k=>{
let s=Sea.create({seats:[0,1],humans:[0,1],seed:9});let steps=0
while(s.round<14||s.turn!==1){Sea.play(s,{type:'end'});if(++steps>30)throw Error("timeline failed")}
localStorage.setItem(k,JSON.stringify(s))
},key)
await p.reload();await click('end');await click('pass')
assert.equal((await read()).winner.type,'time')
console.log('Result',await p.locator('#heading').innerText())
await click('close')
console.log('After X',await p.evaluate(()=>({open:popup.open,view:popup.className})))
assert.equal(await p.locator("dialog[open]").count(),0);await click("results");assert.equal(await p.locator("dialog.results[open]").count(),1)
await p.keyboard.press('Escape')
console.log('After Esc',await p.evaluate(()=>({open:popup.open,view:popup.className})))
await p.screenshot({path:path.join(out,'sea-after-dismiss.png')})
assert.equal(await p.locator("dialog[open]").count(),0);await click("results");await p.locator("#popup [data-do=setup]").click();await click("start");assert.equal((await read()).winner,null);console.log("re-open results -> new game OK")
}finally{await b.close()}
})().catch(e=>{console.error(e);process.exit(1)})
