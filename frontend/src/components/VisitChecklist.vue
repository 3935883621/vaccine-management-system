<script setup>
import AppIcon from './AppIcon.vue'
const items = [
  { icon: 'appointments', title: '核对预约', text: '疫苗、日期与接种时段' },
  { icon: 'records', title: '带好证件', text: '准备本人有效证件' },
  { icon: 'institutions', title: '确认地点', text: '提前安排到场路线' },
]
</script>

<template>
  <div class="visit-checklist" aria-label="出发前准备清单">
    <span class="checklist-orbit" aria-hidden="true"></span>
    <span class="checklist-orbit orbit-small" aria-hidden="true"></span>
    <div class="checklist-sheet">
      <div class="sheet-heading"><span>BEFORE YOU GO</span><AppIcon name="appointments" /></div>
      <h3>安心出发清单</h3>
      <p class="sheet-subtitle">三件小事，让到场更从容。</p>
      <ol>
        <li v-for="(item,index) in items" :key="item.title">
          <span class="item-icon"><AppIcon :name="item.icon" /></span>
          <div><h4>{{ item.title }}</h4><p>{{ item.text }}</p></div>
          <span class="item-index">0{{ index + 1 }}</span>
        </li>
      </ol>
      <div class="sheet-footer"><span class="footer-dot"></span>出发前，记得再看一眼预约信息</div>
    </div>
    <span class="checklist-caption">A LITTLE PREPARATION.<br>A LITTLE MORE PEACE.</span>
  </div>
</template>

<style scoped>
.visit-checklist{position:relative;isolation:isolate;display:grid;place-items:center;min-height:410px;padding:38px 30px 55px;background:#eaf0e2;border:1px solid #e0e7d6;border-radius:130px 130px 7px 7px;overflow:hidden}
.checklist-orbit{position:absolute;z-index:-1;width:390px;height:390px;border:1px solid #d1ddc4;border-radius:50%;top:-115px;right:-160px}.orbit-small{width:260px;height:260px;top:auto;right:auto;bottom:-140px;left:-130px}
.checklist-sheet{width:100%;max-width:340px;padding:24px;background:#fffef8;border:1px solid #dbe4d0;border-radius:8px;box-shadow:0 14px 26px #4a634010;transform:rotate(-3deg);transition:transform .45s cubic-bezier(.22,1,.36,1),box-shadow .45s}
.sheet-heading{display:flex;align-items:center;justify-content:space-between;font-size:8px;letter-spacing:1.7px;color:#7b8d69}.sheet-heading svg{width:19px;height:19px}.checklist-sheet h3{font-family:var(--care-display-font);font-size:24px;font-weight:500;margin:16px 0 8px;color:#38543c}.sheet-subtitle{font-size:11px;color:#778867}
.checklist-sheet ol{list-style:none;margin-top:23px}.checklist-sheet li{display:flex;align-items:center;gap:12px;padding:14px 0;border-top:1px solid #e7ebde}.item-icon{display:grid;place-items:center;width:34px;height:36px;border-radius:7px;background:#f0f4e9;color:#6c875d;flex-shrink:0}.item-icon svg{width:18px;height:18px}.checklist-sheet h4{font-size:13px;font-weight:500;color:#486043}.checklist-sheet li p{font-size:10px;color:#7d8e6e;margin-top:5px}.item-index{margin-left:auto;font:italic 11px Georgia,serif;color:#98a686}
.sheet-footer{display:flex;align-items:center;gap:7px;margin-top:8px;padding-top:14px;border-top:1px dashed #dfe7d3;font-size:9px;color:#7e8f6d}.footer-dot{width:4px;height:4px;background:#849e6c;border-radius:50%}.checklist-caption{position:absolute;bottom:17px;left:30px;font-size:8px;line-height:1.8;letter-spacing:1.4px;color:#7a8f68}
@media(hover:hover) and (pointer:fine){.visit-checklist:hover .checklist-sheet{transform:rotate(0deg) translateY(-3px);box-shadow:0 18px 30px #4a634018}}
@media(max-width:560px){.visit-checklist{padding:30px 22px 48px;min-height:390px;border-radius:110px 110px 7px 7px}.checklist-sheet{padding:22px}.checklist-sheet h3{font-size:23px}.checklist-caption{left:22px;font-size:7px}}
</style>
