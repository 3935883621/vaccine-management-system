// Records the real UI against an isolated temporary backend. Never uses the main demo database.
const { chromium } = require('playwright')
const fs=require('node:fs'), path=require('node:path'), http=require('node:http'), crypto=require('node:crypto'), assert=require('node:assert/strict')
const root=path.resolve(__dirname,'..'), session=JSON.parse(fs.readFileSync(path.join(root,'.runtime/recording/session.json'),'utf8').replace(/^\uFEFF/,''))
assert.match(session.database,/^vaccine_simple_test_[a-f0-9]{32}$/)
const base='http://127.0.0.1:4452', out=path.join(root,'output/video')
fs.mkdirSync(out,{recursive:true})
const videoFile=path.join(out,'疫苗管理系统_核心业务操作演示.mp4')
const server=http.createServer((req,res)=>{
  const target=req.url.startsWith('/api/')?4451:4442
  const upstream=http.request({hostname:target===4442?'localhost':'127.0.0.1',port:target,path:req.url,method:req.method,headers:{...req.headers,host:`localhost:${target}`}},r=>{res.writeHead(r.statusCode,r.headers);r.pipe(res)})
  upstream.on('error',e=>{res.writeHead(502);res.end(e.message)});req.pipe(upstream)
})
const pause=ms=>new Promise(r=>setTimeout(r,ms))
;(async()=>{
  await new Promise(r=>server.listen(4452,'127.0.0.1',r))
  const browser=await chromium.launch({headless:true,executablePath:'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',args:['--disable-background-timer-throttling','--disable-renderer-backgrounding','--disable-backgrounding-occluded-windows']})
  let main, recorder, cdp, started=0, recording=false
  const chapters=[], errors=[]
  async function api(method,url,data,token){const r=await fetch(base+'/api/'+url,{method,headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},...(data?{body:JSON.stringify(data)}:{})});const b=await r.json();assert.equal(r.status,200,url+': '+b.message);return b.data}
  try {
    const health=await api('GET','ping');assert.equal(health.tables,8)
    const password=fs.readFileSync(path.join(root,'.runtime/recording/session/bootstrap-admin.txt'),'utf8').split('\n').find(s=>s.startsWith('初始密码：')).slice(5).trim()
    const users={SUPER_ADMIN:await api('POST','auth/login',{username:'admin',password})}
    const civil=ms=>new Date(ms+8*3600000).toISOString().slice(0,19)
    const day=civil(Date.now()+2*86400000).slice(0,10), prep=civil(Date.now()+86400000).slice(0,10)+'T08:00:00'
    const control=(time)=>api('PUT','demo-clock/control',{action:'SET',mode:'FROZEN',time},users.SUPER_ADMIN.token)
    await control(prep)
    for(const [role,username,name] of [['WAREHOUSE_ADMIN','video_warehouse','演示仓管'],['SCHEDULER','video_scheduler','演示排班员'],['NURSE','video_nurse_a','演示护士甲'],['NURSE_B','video_nurse_b','演示护士乙']]){
      const password='Video-'+crypto.randomUUID()+'!', actual=role==='NURSE_B'?'NURSE':role
      await api('POST','accounts',{username,password,role:actual,display_name:name,phone:'13800000000',qualification_ref:'演示资格已核验',training_ref:'演示培训已核验'},users.SUPER_ADMIN.token)
      users[role]=await api('POST','auth/login',{username,password})
    }
    const rp='Video-'+crypto.randomUUID()+'!'
    await api('POST','auth/register',{username:'video_resident',password:rp,name:'演示居民',phone:'13800000000',birth_date:'2000-01-01',document_type:'PASSPORT',document_no:'VIDEO-RESIDENT-001'})
    users.RESIDENT=await api('POST','auth/login',{username:'video_resident',password:rp})
    const rooms=await api('GET','rooms',undefined,users.SUPER_ADMIN.token)
    await api('PUT',`rooms/${rooms[0].room_id}`,{code:'ROOM-A',name:'接种一室',location:'一层101室',max_shift_capacity:8},users.SUPER_ADMIN.token)
    await api('POST','rooms',{code:'ROOM-B',name:'接种二室',location:'一层102室',max_shift_capacity:8},users.SUPER_ADMIN.token)
    await api('POST','vaccines',{name:'虚构演示疫苗',specification:'1剂/支',manufacturer:'虚构演示企业',license_holder:'虚构持有人',batch_no:'VIDEO-DEMO-001',expiry_date:day.replace(/^\d{4}/,String(Number(day.slice(0,4))+2)),service_category:'NON_PROGRAM'},users.WAREHOUSE_ADMIN.token)
    main=await browser.newPage({viewport:{width:1440,height:900},deviceScaleFactor:1})
    main.on('pageerror',e=>errors.push(e.message))
    await main.addInitScript(()=>document.addEventListener('DOMContentLoaded',()=>{
      const cursor=document.createElement('div');cursor.style.cssText='position:fixed;z-index:2147483647;pointer-events:none;width:18px;height:18px;border:3px solid #e8a546;border-radius:50%;left:-50px;top:-50px;box-shadow:0 0 0 4px #e8a54633';document.body.append(cursor)
      document.addEventListener('mousemove',e=>{cursor.style.left=e.clientX-9+'px';cursor.style.top=e.clientY-9+'px'})
      document.addEventListener('pointerdown',()=>{cursor.style.background='#e8a54699';setTimeout(()=>cursor.style.background='transparent',220)})
    }))
    async function enter(role,section){await main.goto(base+'/login');await main.evaluate(data=>localStorage.setItem('vaccine_simple_v1_auth',JSON.stringify(data)),users[role]);await main.goto(base+'/console/'+section);await main.getByRole('heading',{level:1}).waitFor();await main.waitForFunction(()=>!document.querySelector('.el-loading-mask'));await pause(300)}
    const field=label=>main.locator('.el-dialog .el-form-item').filter({has:main.getByText(label,{exact:true})})
    async function fill(label,value){const input=field(label).locator('input').first();await input.fill(value);await input.press('Tab')}
    async function choose(label,value){await field(label).locator('.el-select').click();await main.getByRole('option',{name:value,exact:true}).click()}
    async function save(){const response=main.waitForResponse(r=>r.url().includes('/api/')&&['POST','PUT'].includes(r.request().method()));await main.locator('.el-dialog').getByRole('button',{name:'保存',exact:true}).click();assert.equal((await response).status(),200);await main.locator('.el-dialog').waitFor({state:'hidden'});await pause(350)}
    async function confirm(button,ending){const response=main.waitForResponse(r=>r.url().endsWith(ending)&&r.request().method()==='POST');await button.click();await main.getByRole('button',{name:'确定',exact:true}).click();assert.equal((await response).status(),200);await pause(350)}
    recorder=await browser.newPage({viewport:{width:1440,height:980}})
    await recorder.setContent('<canvas id="screen" width="1440" height="980"></canvas>')
    await recorder.evaluate(()=>{
      const canvas=document.getElementById('screen'),ctx=canvas.getContext('2d');window.frames=[];window.caption=['核心业务操作演示','单机构 · 多接种室 · 固定课表 · 预约与接种闭环'];window.elapsed=0
      const stream=canvas.captureStream(20);window.recorder=new MediaRecorder(stream,{mimeType:'video/mp4;codecs=avc1.42E01E',videoBitsPerSecond:2400000})
      window.recorder.ondataavailable=e=>{if(e.data.size)window.frames.push(e.data)}
      window.paint=async data=>{const img=new Image();img.src='data:image/jpeg;base64,'+data;await img.decode();ctx.drawImage(img,0,0,1440,900);ctx.fillStyle='#153e35';ctx.fillRect(0,900,1440,80);ctx.fillStyle='#f0cf8e';ctx.font='bold 24px "Microsoft YaHei"';ctx.fillText(window.caption[0],28,932);ctx.fillStyle='white';ctx.font='19px "Microsoft YaHei"';ctx.fillText(window.caption[1],28,963);ctx.fillStyle='#c7a76e';ctx.fillRect(0,976,1440*Math.min(window.elapsed/100,1),4)}
    })
    await enter('WAREHOUSE_ADMIN','receipts')
    cdp=await main.context().newCDPSession(main)
    let latest=null, drawing=false
    cdp.on('Page.screencastFrame',async e=>{
      await cdp.send('Page.screencastFrameAck',{sessionId:e.sessionId}).catch(()=>{})
      latest=e.data;if(drawing)return;drawing=true
      while(latest){const data=latest;latest=null;await recorder.evaluate(({data,elapsed})=>{window.elapsed=elapsed;return window.paint(data)},{data,elapsed:(Date.now()-started)/1000}).catch(()=>{})}
      drawing=false
    })
    await cdp.send('Page.startScreencast',{format:'jpeg',quality:85,maxWidth:1440,maxHeight:900,everyNthFrame:1})
    await pause(300);await recorder.evaluate(()=>window.recorder.start(1000));started=Date.now();recording=true
    async function caption(title,description){const seconds=Number(((Date.now()-started)/1000).toFixed(2));chapters.push({seconds,title,description});await recorder.evaluate(c=>window.caption=c,[title,description]);await main.mouse.move(1380,30);console.log(JSON.stringify({chapter:title,seconds}));assert.ok(seconds<116,'Recording exceeded 116 seconds')}
    async function holdUntil(seconds){await pause(Math.max(0,seconds*1000-(Date.now()-started)))}
    await caption('01 仓管｜疫苗入库','已准备五角色账号、接种室和疫苗批次；所有资料均为虚构演示数据。')
    await main.getByRole('button',{name:'确认入库',exact:true}).click();await choose('疫苗批次','虚构演示疫苗 · VIDEO-DEMO-001');await fill('剂数','20')
    for(const [label,value] of [['凭据行','VIDEO-001'],['包装换算','20支，每支1剂'],['来源机构','虚构来源机构'],['配送单位','虚构配送单位'],['验收引用','演示验收已通过'],['温度引用','演示温度记录合格']])await fill(label,value)
    await pause(800);await save();await caption('01 仓管｜入库成功','入库20剂，保存来源、验收及温度记录；实物库存增加20剂。');await holdUntil(13)
    await caption('02 排班员｜固定课表放号','选择接种室、护士和疫苗；每班60分钟，间隔至少15分钟，推荐8人。')
    await enter('SCHEDULER','shifts')
    async function makeShift(room,nurse,available){await main.getByRole('button',{name:'创建班次',exact:true}).click();await choose('接种室',`${room} · 一层${room==='接种一室'?'101':'102'}室 · 每班上限8`);await choose('接种护士',nurse);await choose('疫苗批次',`虚构演示疫苗 · VIDEO-DEMO-001 · 可用${available}`);await fill('服务日期（北京时间）',day);await choose('课表时段','09:00–10:00');assert.equal(await field('容量').locator('input').inputValue(),'8');await pause(500);await save();const row=main.locator('.el-table__row').filter({hasText:room}).filter({hasText:'草稿'});const shifts=await api('GET','shifts',undefined,users.SCHEDULER.token);const s=shifts.find(s=>s.status==='DRAFT');await confirm(row.getByRole('button',{name:'发布',exact:true}),`/shifts/${s.shift_id}/publish`)}
    await makeShift('接种一室','演示护士甲',20);await makeShift('接种二室','演示护士乙',12)
    await caption('03 多室课表｜并行服务','两室同为09:00–10:00，由不同护士负责；共享20剂，预留16剂。')
    await main.getByRole('link',{name:'接种课表',exact:true}).click();await main.locator('.timetable-toolbar input').fill(day);await main.locator('.timetable-toolbar input').press('Enter');await main.getByRole('button',{name:'刷新课表',exact:true}).click();await main.locator('.timetable-shift').first().waitFor();await holdUntil(39)
    await caption('04 居民｜查询并预约','查看疫苗、时间、接种室和余位；本人预约提交后立即生效。')
    await enter('RESIDENT','catalogue');await main.locator('.slot').filter({hasText:'演示护士甲'}).getByRole('button',{name:'本人预约',exact:true}).click();const booking=main.waitForResponse(r=>r.url().endsWith('/api/appointments')&&r.request().method()==='POST');await main.getByRole('button',{name:'确定',exact:true}).click();assert.equal((await booking).status(),200);await main.waitForURL('**/console/appointments');await main.getByText('已预约',{exact:true}).first().waitFor();await holdUntil(48)
    await caption('05 超管｜演示时间推进','在独立演示环境中，将系统业务时间移至班次开始；真实时间单独显示。')
    async function clockTo(time){await enter('SUPER_ADMIN','clock');const input=main.locator('.el-form-item').filter({has:main.getByText('指定模拟时间（北京时间）',{exact:true})}).locator('input');await input.fill(time.replace('T',' '));await input.press('Tab');const r=main.waitForResponse(r=>r.url().endsWith('/demo-clock/control')&&r.request().method()==='PUT');await main.getByRole('button',{name:'应用指定时间',exact:true}).click();assert.equal((await r).status(),200);await pause(600)}
    await clockTo(day+'T09:00:00');await holdUntil(54)
    await caption('06 护士｜现场核查与知情告知','护士仅处理本人负责的班次，核查通过并登记告知后才能完成接种。')
    await enter('NURSE','appointments');await main.getByRole('button',{name:'核查',exact:true}).click();await fill('核查引用','演示现场核查合格');await fill('告知引用','演示知情告知已完成');await pause(500);await save();await holdUntil(62)
    await caption('07 护士｜登记完成接种','记录部位、途径、剂量和追溯信息；完成1人，实物与预留各减1剂。')
    await main.getByRole('button',{name:'完成接种',exact:true}).click();for(const [label,value]of [['接种部位','演示左上臂'],['接种途径','演示肌内注射'],['剂量说明','演示1剂'],['追溯信息','VIDEO-TRACE-001'],['接种备注','仅软件演示，无真实接种']])await fill(label,value);await pause(500);await save();await main.getByText('已接种',{exact:true}).first().waitFor();await holdUntil(72)
    await caption('08 居民｜查看接种结果','接种结果同步到本人预约记录，可查看实际时间、追溯信息等详情。')
    await enter('RESIDENT','appointments');await main.getByText('已接种',{exact:true}).first().waitFor();await holdUntil(78)
    await caption('09 排班员｜核对关班','演示时间推进至10:00；核对两室服务并关班，分别释放各班未使用预留。')
    await clockTo(day+'T10:00:00');await enter('SCHEDULER','shifts')
    for(const room of ['接种一室','接种二室']){const shifts=await api('GET','shifts',undefined,users.SCHEDULER.token);const s=shifts.find(s=>s.room_name===room);await confirm(main.locator('.el-table__row').filter({hasText:room}).getByRole('button',{name:'核对结束',exact:true}),`/shifts/${s.shift_id}/end`)}
    await caption('10 仓管｜库存对账闭环','20剂入库 → 两室各放号8人 → 完成1人 → 关班：实物19、预留0、可用19。')
    await enter('WAREHOUSE_ADMIN','inventory-check');const balance=(await api('GET','inventory-check',undefined,users.WAREHOUSE_ADMIN.token))[0];assert.equal(balance.physical_quantity,19);assert.equal(balance.reserved_quantity,0);assert.equal(Number(balance.physical_difference),0);assert.equal(Number(balance.reserved_difference),0);await holdUntil(101)
    await caption('演示完成｜业务与库存一致','五角色协作；多室固定课表、居民预约、护士接种、库存对账形成完整闭环。')
    await holdUntil(106)
    const elapsed=(Date.now()-started)/1000;assert.ok(elapsed<120)
    await cdp.send('Page.stopScreencast')
    const bytes=await recorder.evaluate(async()=>{const done=new Promise(r=>window.recorder.onstop=r);window.recorder.stop();await done;const blob=new Blob(window.frames,{type:'video/mp4'});const data=new Uint8Array(await blob.arrayBuffer());let text='';for(let i=0;i<data.length;i+=16384)text+=String.fromCharCode(...data.subarray(i,i+16384));return btoa(text)})
    recording=false;fs.writeFileSync(videoFile,Buffer.from(bytes,'base64'));assert.deepEqual(errors,[])
    fs.writeFileSync(path.join(out,'录屏章节与验证.json'),JSON.stringify({file:path.basename(videoFile),duration_seconds:elapsed,width:1440,height:980,chapters,stock:{physical:19,reserved:0,available:19},page_errors:errors,isolated_database:true},null,2))
    await main.screenshot({path:path.join(out,'核心业务录屏封面.png'),fullPage:false})
    console.log(JSON.stringify({result:'PASS',video:videoFile,duration_seconds:elapsed,bytes:fs.statSync(videoFile).size,stock:{physical:19,reserved:0,available:19}}))
  } finally {
    if(recording)await recorder?.evaluate(()=>window.recorder.stop()).catch(()=>{})
    await browser.close();await new Promise(r=>server.close(r))
  }
})().catch(e=>{console.error(e.stack);process.exitCode=1})
