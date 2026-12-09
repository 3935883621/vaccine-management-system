<template>
  <el-card shadow="never">
    <div class="tools"><span>业务作业与进度</span><el-button @click="load" :loading="loading">刷新</el-button></div>
    <el-alert v-if="config.legacyDemonstration" type="warning" :closable="false" title="当前允许简化演示程序；本系统内无记录不代表从未接种。" class="notice" />
    <el-tabs v-model="tab" @tab-change="load">
      <el-tab-pane v-for="t in tabs" :key="t.key" :name="t.key" :label="t.title" />
    </el-tabs>
    <div class="tools actions">
      <el-input v-model="search" placeholder="筛选当前列表" clearable style="max-width:280px" />
      <el-button v-if="tab === 'recipients'" type="primary" @click="binding">申请监护或代办关系</el-button>
      <el-button v-if="tab === 'programs'" type="primary" @click="program">配置程序新版本</el-button>
      <el-button v-if="tab === 'recalls' && role !== 'INSTITUTION_ADMIN'" type="danger" @click="recall">{{ role === 'SUPER_ADMIN' ? '发起批次召回' : '提交召回申请' }}</el-button>
      <el-button v-if="tab === 'adverse'" type="primary" @click="adverse">登记异常事件</el-button>
    </div>
    <el-alert v-if="tab === 'recipients'" type="info" :closable="false" title="申请关系需人工核实；仅输入证件信息不会自动获得档案权限。" class="notice" />
    <el-alert v-if="tab === 'stocks'" type="info" :closable="false" title="盘点填实存总量；报损填损耗量。申请审核前如库存已变化，需重新核对。逐支管理只登记实物真实编码。" class="notice" />
    <el-alert v-if="tab === 'programs'" type="info" :closable="false" title="请依据已核对的程序配置；发布新版本不改写既有疗程，不支持未配置的替换品牌。" class="notice" />
    <el-table :data="filtered" v-loading="loading" max-height="630" :row-key="r => r.id ?? r.appointment_id ?? r.stock_id ?? r.supplyId">
      <el-table-column v-for="c in columns" :key="c[0]" :prop="c[0]" :label="c[1]" :min-width="c[2] || 120" show-overflow-tooltip>
        <template #default="{ row }">{{ display(c[0], row[c[0]]) }}</template>
      </el-table-column>
      <el-table-column label="操作" min-width="245">
        <template #default="{ row }">
          <el-button v-for="a in actions(row)" :key="a.label" size="small" link type="primary" @click="a.run()">{{ a.label }}</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
  <el-dialog v-model="dialog" :title="dialogTitle" width="min(650px,95vw)" :close-on-click-modal="false">
    <el-form label-position="top" @submit.prevent="submit">
      <el-form-item v-for="f in fields" :key="f.key" :label="f.label" :required="!f.optional">
        <el-select v-if="f.options" v-model="form[f.key]" filterable style="width:100%"><el-option v-for="o in f.options" :key="o.value" :value="o.value" :label="o.label" /></el-select>
        <el-input-number v-else-if="f.type === 'number'" v-model="form[f.key]" :min="f.min ?? 0" :max="10000000" />
        <el-date-picker v-else-if="f.type === 'date'" v-model="form[f.key]" type="date" value-format="YYYY-MM-DD" style="width:100%" />
        <el-date-picker v-else-if="f.type === 'datetime'" v-model="form[f.key]" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" style="width:100%" />
        <el-switch v-else-if="f.type === 'boolean'" v-model="form[f.key]" />
        <el-input v-else v-model="form[f.key]" :type="f.type === 'textarea' ? 'textarea' : 'text'" :rows="4" :maxlength="f.max || 500" show-word-limit />
      </el-form-item>
      <template v-if="editingProgram">
        <div class="tools"><strong>分剂规则（连续剂次）</strong><el-button @click="doseRows.push({ doseNumber:doseRows.length+1,minAgeMonths:0,maxAgeMonths:null,minIntervalDays:0 })">添加一剂</el-button></div>
        <div class="dose" v-for="(d,i) in doseRows" :key="i">
          <strong>第 {{ i+1 }} 剂</strong>
          <label>最小月龄<el-input-number v-model="d.minAgeMonths" :min="0" /></label>
          <label>最大月龄（可空）<el-input-number v-model="d.maxAgeMonths" :min="0" /></label>
          <label>与前剂最小间隔天数<el-input-number v-model="d.minIntervalDays" :min="0" /></label>
          <el-button v-if="i === doseRows.length-1 && i > 0" @click="doseRows.pop()">删除本剂</el-button>
        </div>
      </template>
    </el-form>
    <template #footer><el-button @click="dialog=false">取消</el-button><el-button type="primary" :loading="saving" @click="submit">提交</el-button></template>
  </el-dialog>
  <el-dialog v-model="detailDialog" title="业务明细" width="min(1100px,95vw)">
    <template v-for="(list,title) in detail" :key="title"><h3>{{ detailTitles[title] || title }}</h3><el-table :data="list" max-height="350"><el-table-column v-for="key in detailColumns(list)" :key="key" :prop="key" :label="labels[key] || key" min-width="145" show-overflow-tooltip><template #default="{ row }">{{ display(key,row[key]) }}</template></el-table-column></el-table></template>
  </el-dialog>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useAuthStore } from '../stores/auth'
const role = useAuthStore().role
const menus = {
  USER: [['recipients','受种者与授权'],['notices','通知中心']],
  INSTITUTION_ADMIN: [['appointments','预约与补录'],['records','接种记录'],['stocks','库存作业'],['transfers','调拨'],['requests','申请进度'],['observations','留观'],['adverse','异常跟进'],['recalls','召回处置'],['supplies','供货异常'],['supply-returns','退回进度']],
  MANUFACTURER: [['requests','申请进度'],['recalls','批次召回'],['supplies','供货异常'],['supply-returns','退回核实']],
  SUPER_ADMIN: [['requests','业务审核'],['links','关系核实'],['programs','免疫程序'],['transfers','调拨审核'],['recalls','召回管理']],
}
const tabs = (menus[role] || []).map(([key,title]) => ({key,title}))
const tab=ref(tabs[0]?.key),rows=ref([]),loading=ref(false),search=ref(''),catalog=ref({}),config=ref({})
const schema={
 recipients:[['id','档案编号'],['name','受种者'],['birth_date','出生日期'],['relation','关系'],['status','授权状态']],
 notices:[['title','通知'],['content','内容',420],['created_at','时间'],['read_at','已读时间']],
 appointments:[['appointment_id','预约编号'],['recipient_name','受种者'],['vaccine_name','疫苗'],['shift_date','班次日期'],['start_time','开始'],['end_time','结束'],['dose_number','剂次'],['status','预约状态'],['cancel_reason','原因']],
 records:[['id','记录编号'],['recipient_name','受种者'],['vaccine_name','疫苗'],['actual_time','实际接种时间',180],['nurse_name','实际人员'],['dose_number','剂次'],['source','来源']],
 stocks:[['stock_id','库存编号'],['vaccine_name','疫苗'],['batch_no','批次'],['quantity','未锁定量'],['locked_quantity','预约锁定'],['status','库存状态'],['recalled','召回限制'],['unit_tracked','逐支管理'],['expiry_date','效期']],
 transfers:[['id','调拨编号'],['source_stock_id','来源库存'],['from_institution','发出机构'],['to_institution','目标机构'],['quantity','调拨量'],['received_quantity','已收量'],['returned_quantity','已退回'],['status','进度']],
 requests:[['id','申请编号'],['kind','业务类型'],['target_id','关联单据'],['reason','申请原因',200],['status','进度'],['review_note','审核结论',200]],
 links:[['id','关系编号'],['name','受种者'],['user_id','申请账号'],['document_type','证件类型'],['document_no','证件号码',180],['birth_date','出生日期'],['relation','关系'],['evidence','核实依据',240],['status','进度']],
 programs:[['id','程序编号'],['vaccine_name','疫苗'],['version','版本'],['source','来源',240],['demonstration','演示规则']],
 observations:[['id','留观编号'],['record_id','接种记录'],['recipient_name','受种者'],['started_at','开始',180],['expected_end','预计结束',180],['status','状态'],['outcome','结果']],
 adverse:[['id','事件编号'],['record_id','接种记录'],['occurred_at','发生时间',180],['description','描述',200],['treatment','处置'],['referral','转介'],['status','进度']],
 recalls:[['id','召回编号'],['batch_no','批次'],['reason','原因',240],['status','进度'],['conclusion','结论']],
 supplies:[['supplyId','供货编号'],['batchNo','批次'],['institutionName','目标机构'],['quantity','发出量'],['receivedQuantity','已入库量'],['status','状态']],
 'supply-returns':[['id','退回编号'],['supply_id','供货编号'],['stock_id','来源库存'],['quantity','退回量'],['status','进度'],['reason','原因']],
}
const columns=computed(()=>schema[tab.value]||[])
const filtered=computed(()=>rows.value.filter(r=>JSON.stringify(r).toLowerCase().includes(search.value.toLowerCase())))
const terms={PENDING:'待审核',ACTIVE:'有效',REJECTED:'未通过',APPROVED:'已通过',REVOKED:'已解除',SELF:'本人',GUARDIAN:'监护人',DELEGATE:'成人代办',OBSERVING:'留观中',LEFT:'已离开',OPEN:'跟进中',CLOSED:'已结案',IN_TRANSIT:'在途',RETURNING:'退回途中',RECEIVED:'已核实退回',NORMAL:'现场确认',SUPPLEMENT:'补录',CORRECTION:'更正',LEGACY_UNVERIFIED:'旧数据未核实',VACCINE:'疫苗资料',LOSS:'报损',STOCKTAKE:'盘点',DESTROY:'销毁',RECALL:'召回',ID_CARD:'居民身份证',PASSPORT:'护照',BIRTH_CERTIFICATE:'出生证明',NONE:'暂无证件',AVAILABLE:'可用',CONSUMED:'已接种',DESTROYED:'已销毁'}
function display(k,v){if(v==null)return '—';if(k==='status'&&typeof v==='number'){return ({appointments:{1:'待接种',2:'已完成',3:'已取消',4:'爽约'},stocks:{1:'正常',2:'临期',3:'过期锁定',4:'已销毁'},supplies:{1:'已发出/部分收货',2:'已入库',3:'已撤销',4:'异常结案',5:'草稿'}}[tab.value]||{})[v]||v}if(['unit_tracked','recalled','demonstration'].includes(k))return v?'是':'否';if(typeof v==='object')return JSON.stringify(v);return terms[v]||String(v).replace('T',' ')}
async function load(){loading.value=true;try{const path=tab.value==='supplies'?(role==='MANUFACTURER'?'/api/manufacturer/supplies':'/api/institution-admin/supplies'):`/api/workflow/${tab.value}`;rows.value=(await http.get(path)).data||[]}finally{loading.value=false}}
onMounted(async()=>{try{const [c,f]=await Promise.all([http.get('/api/workflow/catalog'),http.get('/api/workflow/config')]);catalog.value=c.data;config.value=f.data;await load()}catch{}})
const dialog=ref(false),dialogTitle=ref(''),fields=ref([]),form=ref({}),saving=ref(false),editingProgram=ref(false),doseRows=ref([])
let submitAction=null
const text=(key,label,optional=false)=>({key,label,optional,max:['name','documentNo','version'].includes(key)?50:500})
const num=(key,label,min=0)=>({key,label,type:'number',min})
const opts=(key,label,source)=>({key,label,options:(catalog.value[source]||[]).map(x=>({value:x.id,label:`${x.name}（${x.id}）`}))})
const reason=text('reason','原因与核实说明')
function open(title,fs,url,defaults={},transform=x=>x){editingProgram.value=false;dialogTitle.value=title;fields.value=fs;form.value={...defaults};submitAction=async()=>http.post(url,transform({...form.value}));dialog.value=true}
async function submit(){for(const f of fields.value){const v=form.value[f.key];if(!f.optional&&(v===undefined||v===null||v==='')){ElMessage.warning(`请填写${f.label}`);return}}saving.value=true;try{await submitAction();ElMessage.success('已提交，请查看最新状态');dialog.value=false;await load()}finally{saving.value=false}}
function decision(title,url){open(title,[text('note','审核结论'),{key:'approve',label:'是否通过',type:'boolean'}],url,{approve:false})}
function binding(){open('申请受种者授权',[text('name','受种者姓名'),{key:'documentType',label:'证件类型',options:['ID_CARD','PASSPORT','BIRTH_CERTIFICATE','NONE'].map(v=>({value:v,label:terms[v]}))},text('documentNo','证件号码（暂无证件可空）',true),{key:'birthDate',label:'出生日期',type:'date'},{key:'gender',label:'性别',options:[{value:1,label:'男'},{value:2,label:'女'}]},{key:'relation',label:'关系',options:[{value:'GUARDIAN',label:'儿童监护人'},{value:'DELEGATE',label:'成人代办'}]},text('evidence','关系核实依据')],'/api/workflow/recipients/bind',{documentType:'ID_CARD',gender:1,relation:'GUARDIAN'})}
function program(){open('发布程序版本',[opts('vaccineId','疫苗','vaccines'),text('version','版本'),text('source','已核对的规则来源'),{key:'demonstration',label:'仅演示规则',type:'boolean'}],'/api/workflow/programs',{demonstration:false},x=>({...x,doses:doseRows.value.map((d,i)=>({...d,doseNumber:i+1,maxAgeMonths:d.maxAgeMonths??null}))}));editingProgram.value=true;doseRows.value=[{doseNumber:1,minAgeMonths:0,maxAgeMonths:null,minIntervalDays:0}]}
function recall(){open(role==='SUPER_ADMIN'?'发起批次召回':'申请召回',[opts('batchId','生产批次','batches'),reason],'/unused');submitAction=()=>http.post(`/api/workflow/recalls/${form.value.batchId}`,{reason:form.value.reason})}
function adverse(record){open('登记异常事件',[num('recordId','接种记录编号',1),{key:'occurredAt',label:'发生时间',type:'datetime'},text('description','异常描述'),text('treatment','现场处置',true),text('referral','转介情况',true)],'/api/workflow/adverse',record?{recordId:record.id}:{})}
const detailDialog=ref(false),detail=ref({}),detailTitles={stocks:'关联实物库存',records:'已接种记录',actions:'处置记录',lineage:'库存交接来源链',events:'库存变动流水',units:'包装单位',doses:'分剂规则',application:'申请内容'}
const labels={institution_name:'机构',manufacturer_name:'生产商',production_date:'生产日期',expiry_date:'效期',supply_id:'原始供货编号',transfer_id:'来源调拨编号',batch_no:'批次号',id:'编号',stock_id:'库存编号',institution_id:'机构编号',event_type:'业务事件',before_quantity:'变更前未锁定量',after_quantity:'变更后未锁定量',before_locked:'变更前锁定量',after_locked:'变更后锁定量',physical_delta:'实物增减',reason:'原因',created_at:'时间',actor_id:'经办账号',actor_role:'经办角色',code:'包装码',status:'状态',batch_id:'批次编号',record_id:'接种记录',vaccine_name:'疫苗',recipient_name:'受种者',actual_time:'实际接种时间',note:'处置说明',dose_number:'剂次',min_age_months:'最小月龄',max_age_months:'最大月龄',min_interval_days:'最小间隔天数',name:'名称',type:'类型',disease:'疾病',dosesRequired:'全程剂次',description:'说明',evidence:'核实凭据',voidFact:'撤销误确认事实',nurseId:'实际护士',actualTime:'实际时间',quantity:'数量',version:'快照版本'}
const detailColumns=list=>list?.length?Object.keys(list[0]):[]
async function show(url,key){const d=(await http.get(url)).data;detail.value=key?{[key]:d}:d;detailDialog.value=true}
function actions(r){const a=[];const add=(label,run)=>a.push({label,run});const id=r.id??r.appointment_id??r.stock_id??r.supplyId
 if(tab.value==='recipients'&&r.relation!=='SELF'&&r.status==='ACTIVE')add('解除授权',()=>open('解除授权',[reason],'/unused',{},x=>x));
 if(tab.value==='recipients'&&r.relation!=='SELF'&&r.status==='ACTIVE')a[a.length-1].run=()=>{open('解除本人授权',[reason],'/unused');submitAction=()=>http.delete(`/api/workflow/links/${r.link_id}`)}
 if(tab.value==='notices'&&!r.read_at)add('标记已读',async()=>{await http.post(`/api/workflow/notices/${id}/read`);await load()})
 if(tab.value==='links'&&r.status==='PENDING')add('核实关系',()=>decision('请核实身份及监护/代办依据',`/api/workflow/links/${id}/review`))
 if(tab.value==='requests'){add('查看申请',()=>{detail.value={application:[typeof r.payload==='string'?JSON.parse(r.payload):r.payload]};detailDialog.value=true});if(role==='SUPER_ADMIN'&&r.status==='PENDING')add('审核',()=>decision('审核业务申请',`/api/workflow/requests/${id}/review`))}
 if(tab.value==='appointments'){
   if(r.status===1){add('单人暂缓/取消',()=>open('结束单条预约',[reason],`/api/workflow/appointments/${id}/cancel`));add('本机构改约',()=>open('选择新班次，失败将保留原预约',[opts('targetShiftId','新班次','shifts'),reason],`/api/workflow/appointments/${id}/reschedule`))}
   add(r.record_id?'申请更正':'申请补录',()=>open('核实实际接种事实后提交审核',[opts('nurseId','实际接种护士','nurses'),{key:'actualTime',label:'实际接种时间',type:'datetime'},reason,text('evidence','核实凭据与依据'),...(r.record_id?[{key:'voidFact',label:'撤销误确认事实（不自动退回库存，需另行盘点）',type:'boolean'}]:[])],`/api/workflow/appointments/${id}/${r.record_id?'correction':'supplement'}`,{recordId:r.record_id}))
 }
 if(tab.value==='records')add('登记异常',()=>adverse(r))
 if(tab.value==='stocks'){
   add('流水',()=>show(`/api/workflow/stocks/${id}/events`,'events'))
   add('来源链',()=>show(`/api/workflow/stocks/${id}/lineage`,'lineage'))
   if(r.status!==4){for(const [kind,title] of [['STOCKTAKE','盘点'],['LOSS','报损'],['DESTROY','销毁']])add(title,()=>open(`${title}申请`,[num('quantity',kind==='STOCKTAKE'?'实际实存总量':'数量'),reason,{key:'codes',label:'逐支盘点/报损填差异包装码，每行一支；全量销毁或批次库存留空',type:'textarea',optional:true,max:100000}],`/api/workflow/stocks/${id}/request`,{kind,quantity:kind==='DESTROY'?r.quantity:0},x=>({...x,codes:x.codes?x.codes.split(/\r?\n/).map(s=>s.trim()).filter(Boolean):[]})))
   add('申请调拨',()=>open('申请调拨',[opts('targetInstitutionId','接收机构','institutions'),num('quantity','调拨数量',1),reason,{key:'codes',label:'逐支库存填包装码，每行一支；批次库存留空',type:'textarea',optional:true,max:100000}],`/api/workflow/stocks/${id}/transfer`,{},x=>({...x,codes:x.codes?x.codes.split(/\r?\n/).map(s=>s.trim()).filter(Boolean):[]})))
   if(!r.unit_tracked)add('登记逐支编码',()=>open('一次登记全部真实实物编码',[{key:'codes',label:'每行一支真实包装码，数量须等于余额',type:'textarea',max:100000}],`/api/workflow/stocks/${id}/units`,{},x=>({codes:x.codes.split(/\r?\n/).map(s=>s.trim()).filter(Boolean)})))}
   if(r.unit_tracked)add('包装明细',()=>show(`/api/workflow/stocks/${id}/units`,'units'))
   if(!r.transfer_id&&r.status!==4)add('已入库退货',()=>open('记录实物退回，厂商核实收到后回补供货额度',[num('quantity','实际退货数量',1),reason,{key:'codes',label:'逐支库存填实际退回包装码，每行一支',type:'textarea',optional:true,max:100000}],`/api/workflow/supplies/${r.supply_id}/action`,{action:'RETURN_RECEIVED',stockId:id},x=>({...x,codes:x.codes?x.codes.split(/\r?\n/).map(s=>s.trim()).filter(Boolean):[]})))
 }
 if(tab.value==='transfers'){
   if(role==='SUPER_ADMIN'&&r.status==='PENDING')add('审核调拨',()=>decision('审核后按实际发出记在途',`/api/workflow/transfers/${id}/review`))
   if(role==='INSTITUTION_ADMIN'&&r.status==='IN_TRANSIT'){add('确认收到',()=>open('仅接收机构可操作',[num('quantity','实际收到数量',1)],`/api/workflow/transfers/${id}/receive`));add('确认退回',()=>open('仅原发出机构确认实际退回量',[num('quantity','实际退回数量',1)],`/api/workflow/transfers/${id}/return`))}
 }
 if(tab.value==='observations'&&r.status==='OBSERVING')add('记录实际离开',()=>open('记录离开及留观情况',[reason],`/api/workflow/observations/${id}/leave`))
 if(tab.value==='adverse')add('跟进',()=>open('记录处置与转介，不判定因果关系',[text('treatment','跟进处置'),text('referral','转介情况',true),{key:'close',label:'结束跟进',type:'boolean'}],`/api/workflow/adverse/${id}/follow`,{treatment:r.treatment,referral:r.referral,close:false}))
 if(tab.value==='programs')add('分剂规则',()=>show(`/api/workflow/programs/${id}/doses`,'doses'))
 if(tab.value==='recalls'){
   if(role!=='MANUFACTURER')add('影响清单',()=>show(`/api/workflow/recalls/${id}/impact`))
   if(role==='INSTITUTION_ADMIN')add('记录处置',()=>open('记录实物处置及受种者联络情况',[reason],`/api/workflow/recalls/${id}/action`))
   if(role==='SUPER_ADMIN'&&r.status==='ACTIVE')add('结案',()=>open('实物与在途均需完成处置',[reason],`/api/workflow/recalls/${id}/close`))
 }
 if(tab.value==='supplies'){
   if(role==='INSTITUTION_ADMIN'&&r.status===1)add('拒收未入库量',()=>open('记录拒收及退回去向',[num('quantity','本次拒收数量',1),reason],`/api/workflow/supplies/${id}/action`,{action:'REJECT'}))
   if(role==='MANUFACTURER'&&r.status===5){add('发运',()=>open('确认实际发出',[reason],`/api/workflow/supplies/${id}/action`,{action:'DISPATCH',quantity:0}));add('撤销草稿',()=>open('撤销未发运记录',[reason],`/api/workflow/supplies/${id}/action`,{action:'CANCEL',quantity:0}))}
 }
 if(tab.value==='supply-returns'&&role==='MANUFACTURER'&&r.status==='RETURNING')add('核实收到退回',()=>open('实际退回后才恢复可供货额度',[reason],`/api/workflow/supplies/${r.supply_id}/action`,{action:'ACK_RETURN',quantity:id}))
 return a
}
</script>
<style scoped>
.tools{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}.actions{margin:12px 0 18px;justify-content:flex-start}.notice{margin:14px 0}.dose{display:flex;gap:12px;align-items:center;flex-wrap:wrap;border:1px solid #e2e8e6;padding:16px;margin:12px 0}.dose label{font-size:12px;display:grid;gap:8px}h3{margin:18px 0 12px}
</style>
