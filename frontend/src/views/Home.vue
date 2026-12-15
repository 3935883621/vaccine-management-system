<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useAuthStore } from '../stores/auth'
import { roleHome } from '../router'
import AppIcon from '../components/AppIcon.vue'
import BrandMark from '../components/BrandMark.vue'
import VisitChecklist from '../components/VisitChecklist.vue'
import landscape from '../assets/images/care-dawn.webp'
import landscapeMobile from '../assets/images/care-dawn-mobile.webp'
const auth = useAuthStore()
const elevated = ref(false)
let removeScroll
onMounted(() => {
  const update = () => { elevated.value = window.scrollY > 24 }
  update()
  window.addEventListener('scroll', update, { passive: true })
  removeScroll = () => window.removeEventListener('scroll', update)
})
onUnmounted(() => removeScroll?.())
const entry = computed(() => auth.isLoggedIn ? roleHome[auth.role] || '/login' : '/login')
const destination = path => auth.isLoggedIn && auth.role === 'RESIDENT' ? '/console/' + path : entry.value
const services = [
  { icon: 'appointments', title: '在线预约', text: '按日期查找班次，让接种时间配合您的生活安排。', path: 'shifts', action: '查看可约班次', note: '选择疫苗 · 确认时段' },
  { icon: 'query', title: '疫苗查询', text: '查看疫苗规格、批次与服务类别，预约前多一份了解。', path: 'catalogue', action: '查询疫苗信息', note: '批次信息 · 可约余位' },
  { icon: 'records', title: '预约与结果', text: '从预约到接种结果，随时了解自己的服务进度。', path: 'appointments', action: '查看我的预约', note: '本人预约 · 接种结果' },
]
const steps = [['注册与登录', '使用本人信息创建居民账号，核对姓名与联系方式。'], ['选择并预约', '查询疫苗和班次，确认时间、地点后提交本人预约。'], ['按时到场', '携带本人有效证件，按预约时间到场并配合现场核查。']]
const questions = [
  ['第一次使用，如何预约？', '点击「立即预约接种」进入登录页。首次使用请先注册居民账号，登录后查询可约班次，确认疫苗、时间与地点后提交预约。'],
  ['到场前需要准备什么？', '请核对预约信息并携带本人有效证件。接种相关情况请如实告知现场医护人员，是否适宜接种以现场核查为准。'],
  ['行程有变，可以取消吗？', '可以在「我的预约与结果」中查看仍处于已预约状态的记录，选择取消预约并填写原因，具体办理结果以页面提示为准。'],
  ['为什么没有找到可约班次？', '当前筛选条件下可能没有已发布的可约班次。可清除关键词或更换日期重新查询，后续安排以机构发布的班次为准。'],
]
</script>

<template>
  <div class="care-home">
    <a class="skip-link" href="#home-main">跳至主要内容</a>
    <div class="home-announcement">居民疫苗预约服务 <span aria-hidden="true">·</span> 让每一次健康安排，更从容</div>
    <div class="home-nav-bar" :class="{ 'is-elevated': elevated }"><header class="home-nav wrap">
      <router-link class="care-brand" to="/" aria-label="疫苗服务主页"><span class="brand-mark"><BrandMark /></span><span>疫苗服务<small>VACCINATION CARE</small></span></router-link>
      <nav aria-label="主导航"><a href="#services">服务大厅</a><a href="#process">预约流程</a><a href="#guide">接种须知</a><a href="#questions">常见问题</a></nav>
      <router-link class="nav-entry" :to="entry">{{ auth.isLoggedIn ? '进入服务中心' : '登录 / 注册' }} <span aria-hidden="true">↗</span></router-link>
    </header></div>
    <main id="home-main" tabindex="-1">
      <section class="home-hero" aria-labelledby="hero-title">
        <img class="hero-landscape" :src="landscape" :srcset="`${landscapeMobile} 768w, ${landscape} 1536w`" sizes="100vw" alt="" width="1536" height="1024" fetchpriority="high" decoding="async" /><div class="hero-shade"></div>
        <div class="hero-inner wrap"><div class="hero-copy">
          <span class="care-eyebrow"><i></i> HEALTH, AT YOUR PACE</span>
          <h1 id="hero-title">把健康放在心上，<br>把预约安排妥当<span>。</span></h1>
          <p>从一份清晰的接种安排开始，<br>为自己，也为在意的人，多一份安心。</p>
          <div class="hero-actions"><router-link class="care-primary" :to="destination('shifts')">立即预约接种 <span aria-hidden="true">↗</span></router-link><a class="care-secondary" href="#process">了解预约流程 <span aria-hidden="true">→</span></a></div>
          <div class="hero-footnote"><span class="small-check" aria-hidden="true">✓</span> 本人预约，信息随时可查</div>
        </div><div class="landscape-caption"><span>CARE BEGINS WITH A LITTLE PEACE.</span><p>让安心，回归日常。</p></div></div>
      </section>
      <div class="service-ribbon wrap" aria-label="预约服务特点"><span><AppIcon name="appointments" />在线选择班次</span><span><AppIcon name="institutions" />确认接种地点</span><span><AppIcon name="records" />查看预约与结果</span><a href="#guide">到场前准备 <span aria-hidden="true">↗</span></a></div>
      <section id="services" class="home-services wrap">
        <div v-reveal class="section-heading"><div><span class="care-eyebrow">HERE FOR YOUR HEALTH</span><h2>您需要的服务，都在这里</h2></div><p>少一些奔忙，多一份有序。<br>从查询到预约，每一步都清晰。</p></div>
        <div class="service-grid"><router-link v-for="(s,index) in services" :key="s.path" :to="destination(s.path)" v-reveal="index * 80" class="service-card"><div class="service-top"><span class="service-icon"><AppIcon :name="s.icon" /></span><span class="service-number">0{{ index + 1 }}</span></div><h3>{{ s.title }}</h3><p>{{ s.text }}</p><small>{{ s.note }}</small><span class="service-action">{{ s.action }} <span aria-hidden="true">↗</span></span></router-link></div>
      </section>
      <section id="process" class="home-process"><div class="wrap process-layout"><div v-reveal class="process-intro"><span class="care-eyebrow">A SIMPLE PATH TO CARE</span><h2>安排好接种，<br>安心过日常。</h2><p>清晰的流程，是安心的第一步。<br>提前核对信息，让每次到场更从容。</p><router-link class="care-secondary" :to="destination('shifts')">开始我的预约 <span aria-hidden="true">↗</span></router-link></div><ol class="process-list"><li v-for="(step,index) in steps" :key="index" v-reveal="index * 90"><span class="step-index">0{{ index + 1 }}</span><div><h3>{{ step[0] }}</h3><p>{{ step[1] }}</p></div><AppIcon :name="['nurses','appointments','institutions'][index]" /></li></ol></div></section>
      <section id="guide" class="home-guide wrap"><VisitChecklist v-reveal /><div v-reveal class="guide-copy"><span class="care-eyebrow">BEFORE YOUR VISIT</span><h2>出发前，<br>多一份准备。</h2><p>让每一次到场，都有条不紊。</p><ul><li><span aria-hidden="true">✓</span>核对疫苗、预约时间与接种地点</li><li><span aria-hidden="true">✓</span>携带本人有效证件，配合现场核查</li><li><span aria-hidden="true">✓</span>无法到场时，及时办理取消预约</li></ul><router-link class="care-secondary" :to="destination('appointments')">管理我的预约 <span aria-hidden="true">↗</span></router-link></div></section>
      <section id="questions" class="home-questions wrap"><div v-reveal class="section-heading"><div><span class="care-eyebrow">A LITTLE CLARITY</span><h2>预约前，您可能想了解</h2></div><p>把问题说清楚，让安排更轻松。</p></div><div class="question-list"><details v-for="(q,index) in questions" :key="q[0]" v-reveal="index * 45"><summary><span class="question-index">0{{ index + 1 }}</span><span>{{ q[0] }}</span><span class="question-toggle" aria-hidden="true">+</span></summary><p>{{ q[1] }}</p></details></div></section>
      <section v-reveal class="home-closing wrap"><div><span class="care-eyebrow">MAKE TIME FOR YOUR HEALTH</span><h2>下一次接种，从容安排。</h2><p>选择适合自己的班次，迈出健康安排的一小步。</p></div><router-link class="care-primary" :to="destination('shifts')">查看可约班次 <span aria-hidden="true">↗</span></router-link></section>
    </main>
    <footer class="home-footer wrap"><div><router-link class="care-brand" to="/"><span class="brand-mark"><BrandMark /></span><span>疫苗服务<small>VACCINATION CARE</small></span></router-link><p>有序预约，安心接种。</p></div><div class="footer-links"><a href="#services">服务大厅</a><a href="#questions">常见问题</a><router-link :to="entry">{{ auth.isLoggedIn ? '服务中心' : '工作人员登录' }} ↗</router-link></div><small>预约仅限本人使用 · 接种安排以机构发布信息为准</small></footer>
    <div class="mobile-booking"><span>为健康，提前安排<small>查询疫苗与可约班次</small></span><router-link class="care-primary" :to="destination('shifts')">预约接种 <span aria-hidden="true">↗</span></router-link></div>
  </div>
</template>

<style scoped>
.care-home{background:var(--care-cream);color:var(--care-ink)}.wrap{max-width:1280px;padding:0 52px;margin:auto}
.skip-link{position:fixed;top:-60px;left:16px;padding:12px 20px;background:white;color:var(--care-brand);z-index:20}.skip-link:focus{top:8px}
.home-announcement{background:#e9eee5;text-align:center;padding:10px 16px;font-size:11px;color:#536d60;letter-spacing:1px}.home-announcement span{margin:0 13px}
.home-nav{height:94px;display:flex;align-items:center;justify-content:space-between;gap:24px}
.care-brand{display:inline-flex;align-items:center;gap:11px;color:var(--care-ink);text-decoration:none;font-size:21px;font-weight:600;white-space:nowrap}
.brand-mark{width:41px;height:44px;border-radius:13px 13px 13px 3px;background:var(--care-brand);color:white;display:grid;place-items:center}.brand-mark svg{width:24px}.care-brand small{display:block;font-size:8px;font-weight:400;letter-spacing:1.8px;margin-top:6px;color:var(--care-muted)}
.home-nav nav{display:flex;gap:30px}.home-nav nav a,.footer-links a{text-decoration:none;color:#52665a;font-size:13px}.home-nav nav a:hover,.footer-links a:hover{color:var(--care-brand);text-decoration:underline;text-underline-offset:6px}
.nav-entry{display:inline-flex;gap:20px;align-items:center;border:1px solid #b6c5b8;padding:12px 20px;border-radius:4px;color:var(--care-brand);text-decoration:none;font-size:12px}
.home-hero{position:relative;min-height:590px;isolation:isolate;background:#dce5dc;overflow:hidden}.hero-landscape,.hero-shade{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;z-index:-1}.hero-landscape{object-position:center 55%}.hero-shade{background:linear-gradient(90deg,#f4f4e9fa 0%,#f0f2e6e8 27%,#e5ecdf80 54%,#e5ecdf00 74%)}
.hero-inner{min-height:inherit;position:relative;display:flex;align-items:center}.hero-copy{padding:62px 0 64px}
.care-eyebrow{display:inline-flex;align-items:center;gap:10px;font-size:10px;font-weight:500;letter-spacing:2px;color:#537567}.care-eyebrow i{width:5px;height:5px;border-radius:50%;background:#6e967e}
.hero-copy h1{font-family:var(--care-display-font);font-size:clamp(38px,4.2vw,58px);line-height:1.5;letter-spacing:-1px;font-weight:500;margin:25px 0 22px}.hero-copy h1 span{color:#8b9f76}.hero-copy>p{font-size:15px;line-height:2.1;color:#51695b}
.hero-actions{display:flex;align-items:center;gap:30px;margin-top:34px}
.care-primary{display:inline-flex;align-items:center;justify-content:space-between;gap:40px;padding:16px 22px;border-radius:4px;background:var(--care-brand);color:white;font-size:13px;text-decoration:none;transition:background .2s,transform .2s}.care-primary:hover{background:#234f40;transform:translateY(-2px)}
.care-secondary{display:inline-flex;align-items:center;gap:26px;color:var(--care-brand);font-size:13px;text-decoration:none;padding:6px 0;border-bottom:1px solid #9eafa0}
.hero-footnote{display:flex;align-items:center;gap:8px;margin-top:22px;font-size:11px;color:#657c6c}.small-check{width:17px;height:17px;display:grid;place-items:center;border:1px solid #acbeac;border-radius:50%;font-size:10px}
.landscape-caption{position:absolute;right:52px;bottom:36px;color:#3d5d47;text-shadow:none;text-align:right;background:#faf9ecdd;padding:12px 15px;border:1px solid #ffffff70;border-radius:4px}.landscape-caption span{font-size:8px;letter-spacing:2px}.landscape-caption p{font-family:var(--care-display-font);font-size:20px;letter-spacing:3px;margin-top:9px}
.service-ribbon{display:flex;align-items:center;justify-content:space-between;gap:20px;min-height:88px;border-bottom:1px solid var(--care-border)}.service-ribbon>span{display:flex;align-items:center;gap:12px;font-size:12px;color:#5b7264}.service-ribbon svg{width:18px;height:18px;color:#738d78}.service-ribbon a{font-size:11px;text-decoration:none;color:#738474}.service-ribbon a span{margin-left:22px}
.home-services{padding-top:80px;padding-bottom:84px}section[id]{scroll-margin-top:24px}
.section-heading{display:flex;justify-content:space-between;align-items:end;gap:26px;margin-bottom:35px}.section-heading h2,.process-intro h2,.guide-copy h2,.home-closing h2{font-family:var(--care-display-font);font-weight:500;font-size:33px;line-height:1.55;margin-top:16px}.section-heading>p{font-size:12px;color:var(--care-muted);line-height:1.9}
.service-grid{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:22px}.service-card{border:1px solid #dce3d5;border-radius:7px;padding:28px;display:block;text-decoration:none;color:inherit;background:#fffefa;transition:border-color .2s,transform .2s,box-shadow .2s}.service-card:hover{border-color:#8ca68e;transform:translateY(-4px);box-shadow:0 12px 30px #294e3310}
.service-top{display:flex;align-items:center;justify-content:space-between}.service-icon{color:#5f8168;width:45px;height:45px;display:grid;place-items:center;border-radius:50%;background:#edf1e6}.service-icon svg{width:23px;height:23px}.service-number{font-family:Georgia,serif;color:#9ead93;font-size:14px;font-style:italic}
.service-card h3{font-size:21px;font-weight:500;margin:24px 0 12px}.service-card>p{font-size:13px;line-height:1.9;color:#697d6d;min-height:50px}.service-card>small{display:block;margin-top:18px;font-size:10px;color:#87947b}.service-action{display:flex;justify-content:space-between;align-items:center;margin-top:25px;border-top:1px solid #e5eadf;padding-top:18px;color:var(--care-brand);font-size:12px}
.home-process{background:#eaf0e5;padding:64px 0}.process-layout{display:grid;grid-template-columns:1fr 1.3fr;gap:80px;align-items:center}.process-intro h2{font-size:36px}.process-intro p{margin:20px 0 24px;line-height:2;font-size:13px;color:#687f6d}.process-list{list-style:none}.process-list li{display:flex;align-items:start;gap:23px;border-top:1px solid #cedac8;padding:25px 0}.process-list li:last-child{border-bottom:1px solid #cedac8}.step-index{font:italic 20px Georgia,serif;color:#8c9e7e;padding-top:2px}.process-list h3{font-size:17px;font-weight:500;margin-bottom:9px}.process-list p{font-size:12px;line-height:1.9;color:#647b69}.process-list svg{width:21px;height:21px;margin-left:auto;color:#80967a}
.home-guide{display:grid;grid-template-columns:1fr 1fr;gap:80px;align-items:center;padding-top:88px;padding-bottom:88px}.guide-copy>p{color:#71826d;line-height:1.9;margin-top:16px;font-size:13px}.guide-copy ul{list-style:none;display:grid;gap:17px;margin:25px 0 28px}.guide-copy li{display:flex;gap:12px;font-size:13px;line-height:1.8;color:#526b5b}.guide-copy li span{color:#8b9e7b}
.home-questions{padding-top:16px;padding-bottom:80px}.question-list{border-top:1px solid #d9e1d3}.question-list details{border-bottom:1px solid #d9e1d3}.question-list summary{cursor:pointer;display:flex;align-items:center;gap:25px;padding:23px 5px;font-size:15px;line-height:1.7;list-style:none}.question-list summary::-webkit-details-marker{display:none}.question-index{color:#91a085;font:italic 13px Georgia,serif}.question-toggle{margin-left:auto;color:#7e9679;font-size:22px;transition:transform .2s}.question-list details[open] .question-toggle{transform:rotate(45deg)}.question-list details>p{padding:0 45px 24px;max-width:850px;color:#657a68;font-size:13px;line-height:2}
.home-closing{background:#e8eee0;border:1px solid #dce4d2;border-radius:7px;padding:38px 40px;display:flex;justify-content:space-between;align-items:center;gap:30px;max-width:1176px}.home-closing h2{font-size:29px;margin-top:10px}.home-closing p{font-size:12px;line-height:1.9;color:#64795f;margin-top:10px}.home-closing .care-primary{flex-shrink:0}
.home-footer{display:grid;grid-template-columns:1fr auto;gap:28px;padding-top:54px;padding-bottom:30px}.home-footer .brand-mark{width:31px;height:34px;border-radius:10px 10px 10px 2px}.home-footer .brand-mark svg{width:19px}.home-footer .care-brand{font-size:17px}.home-footer .care-brand small{font-size:7px}.home-footer p{font-size:11px;color:#74846e;margin-top:14px}.footer-links{display:flex;align-items:start;gap:30px;padding-top:10px}.home-footer>small{grid-column:1/-1;border-top:1px solid #e2e7db;padding-top:20px;color:#7f8e77;font-size:10px}.mobile-booking{display:none}
@media(max-width:1000px){.wrap{padding-left:30px;padding-right:30px}.home-nav nav{gap:18px}.home-hero{min-height:550px}.hero-copy h1{font-size:46px}.service-card{padding:23px}.process-layout,.home-guide{gap:45px}.home-closing{margin:0 30px}}
@media(max-width:760px){.home-nav{height:80px}.home-nav nav{display:none}.hero-copy h1{font-size:41px}.hero-shade{background:linear-gradient(90deg,#f2f3e8fa 0%,#edf0e3de 42%,#e5ecdf50 100%)}.hero-landscape{object-position:65%}.service-ribbon{gap:12px}.service-ribbon a{display:none}.service-ribbon>span{font-size:11px;gap:6px}.service-grid{gap:12px}.service-card{padding:19px}.service-card h3{font-size:19px}.process-layout{gap:30px}.process-intro h2{font-size:29px}.home-guide{gap:35px}.footer-links{gap:16px}}
@media(max-width:560px){
  .care-home{padding-bottom:78px}.wrap{padding-left:22px;padding-right:22px}.home-announcement{font-size:9px;letter-spacing:.5px}.home-announcement span{margin:0 6px}.care-brand{font-size:19px;gap:9px}.brand-mark{width:35px;height:38px}.care-brand small{font-size:7px;letter-spacing:1.4px}.nav-entry{padding:10px 12px;font-size:11px;gap:13px}
  .home-hero{min-height:650px}.hero-inner{align-items:start}.hero-copy{padding-top:42px}.hero-copy h1{font-size:clamp(30px,8.4vw,42px);letter-spacing:-1px;margin:20px 0}.hero-copy>p{font-size:13px}.care-eyebrow{font-size:9px;letter-spacing:1.5px}.hero-shade{background:linear-gradient(180deg,#f3f3e8fa 0%,#eef0e3e8 39%,#dfeadd20 76%)}.hero-landscape{object-position:68%}.hero-actions{gap:21px;margin-top:26px}.care-primary{padding:15px 18px;font-size:12px;gap:26px}.care-secondary{font-size:12px;gap:14px}.landscape-caption{right:22px;bottom:28px}.landscape-caption p{font-size:17px}.landscape-caption span{font-size:7px}
  .service-ribbon{min-height:76px;justify-content:space-between;gap:8px}.service-ribbon>span{flex-direction:column;gap:8px;font-size:10px}.home-services{padding-top:50px;padding-bottom:50px}.section-heading{margin-bottom:25px}.section-heading h2{font-size:26px}.section-heading>p{display:none}.service-grid{grid-template-columns:1fr;gap:15px}.service-card{padding:24px}.service-card h3{margin-top:20px}.service-card>p{min-height:auto}
  .home-process{padding:42px 0}.process-layout{grid-template-columns:1fr;gap:30px}.process-intro h2 br{display:revert}.process-intro h2{font-size:29px}.process-intro p{margin:16px 0}.process-list li{gap:20px;padding:22px 0}.home-guide{grid-template-columns:1fr;gap:32px;padding-top:50px;padding-bottom:50px}.guide-copy h2{font-size:30px}.guide-copy h2 br{display:none}
  .home-questions{padding-bottom:45px}.question-list summary{font-size:13px;gap:14px;padding:20px 0}.question-list details>p{padding:0 25px 20px;font-size:12px}.home-closing{display:block;margin:0 16px;padding:28px 24px}.home-closing h2{font-size:26px}.home-closing .care-primary{margin-top:24px}.home-footer{grid-template-columns:1fr;gap:23px;padding-top:40px}.footer-links{justify-content:space-between;padding:0}.footer-links a{font-size:12px}.home-footer>small{font-size:9px;line-height:1.8}
  .mobile-booking{position:fixed;bottom:0;left:0;right:0;z-index:10;display:flex;align-items:center;justify-content:space-between;background:#fffef9f5;border-top:1px solid #d6dfce;padding:12px 20px max(12px,env(safe-area-inset-bottom));backdrop-filter:blur(12px)}.mobile-booking>span{font-size:12px;color:var(--care-ink)}.mobile-booking small{display:block;margin-top:4px;font-size:10px;color:#74846d}.mobile-booking .care-primary{padding:12px 18px}
}
</style>
