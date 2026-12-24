<template>
  <div class="landing">
    <header>
      <BrandMark />
      <nav aria-label="公开入口">
        <router-link to="/home">浏览首页 <el-icon><TopRight /></el-icon></router-link>
        <ThemeToggle />
      </nav>
    </header>
    <div class="landing-main">
      <section class="copy" aria-labelledby="landing-title">
        <h1 id="landing-title">从一份讲义，<br><em>到一堂互动课。</em></h1>
        <p class="summary">教师用课程资料备课，学生在讲解中动手做实验。</p>
        <div class="landing-actions">
          <el-button v-if="userStore.isLoggedIn" type="primary" size="large" @click="router.push('/console')">进入工作台</el-button>
          <template v-else>
            <el-button type="primary" size="large" @click="router.push('/login')">登录<el-icon><Right /></el-icon></el-button>
            <el-button size="large" @click="router.push('/register')">注册</el-button>
          </template>
        </div>
        <div class="invitation"><el-icon><Pointer /></el-icon>拖动学习率，观察两次更新后的位置。</div>
      </section>
      <EntryExperiment />
    </div>
  </div>
</template>

<script setup>
import { useRouter } from 'vue-router'
import { Pointer, Right, TopRight } from '@element-plus/icons-vue'
import BrandMark from '@/components/ui/BrandMark.vue'
import ThemeToggle from '@/components/ui/ThemeToggle.vue'
import EntryExperiment from '@/components/learning/EntryExperiment.vue'
import { useUserStore } from '@/store/user'
const router = useRouter()
const userStore = useUserStore()
</script>

<style scoped>
.landing {
  display: flex;
  flex-direction: column;
  min-height: 100dvh;
  background: var(--surface-base);
}
header, nav, nav a, .landing-actions, .eyebrow, .invitation { display: flex; align-items: center; }
header { justify-content: space-between; padding: 14px clamp(22px, 3vw, 54px); border-top: 4px solid #14233b; border-bottom: 1px solid var(--line-subtle); }
nav { gap: 22px; }
nav a { gap: 6px; color: var(--text-body); font-weight: 550; text-decoration: none; }
nav a:hover { color: var(--accent); }
.landing-main {
  flex: 1 1 auto;
  display: grid;
  grid-template-columns: 1.04fr 1fr;
  align-items: center;
  gap: clamp(42px, 6vw, 92px);
  width: min(87%, 1232px);
  margin: 0 auto;
  padding: 54px 0 max(8vh, 56px);
}
.copy { min-width: 0; }
.eyebrow { gap: 10px; color: var(--accent); font-size: 15px; font-weight: 620; margin: 0 0 24px; letter-spacing: .055em; }
.eyebrow::before { content:''; width: 26px; height: 3px; background: var(--accent); }
h1 { font-size: clamp(32px, 4.43vw, 63px); margin: 0; letter-spacing: -.052em; line-height: 1.29; }
em { color: var(--accent); font-style: normal; }
.summary { font-size: clamp(16px, 1.22vw, 19px); line-height: 1.94; max-width: 27em; margin: 26px 0 34px; text-wrap: pretty; color: var(--text-body); }
.landing-actions { gap: 16px; }
.landing-actions .el-button { margin-left: 0; height: 48px; border-radius: var(--radius-sm); font-size: 16px; min-width: 124px; }
.landing-actions .el-button--primary { min-width: 144px; }
.invitation { font-size: 14px; gap: 9px; margin-top: 36px; color: var(--text-subtle); }
.invitation .el-icon { color: var(--accent); font-size: 19px; }
@media(max-width:900px) {
  .landing-main { grid-template-columns: minmax(0,1fr); width: min(89%, 570px); padding: 34px 0; gap: 26px; }
  h1 { font-size: clamp(28px, 9vw, 48px); }
  .invitation { margin-top: 28px; font-size: 13px; }
  .summary { margin: 16px 0 22px; }
  nav { gap: 8px; }
  header { padding: 18px; }
  header :deep(.brand-words span) { display: none; }
  .landing-actions .el-button { min-width: 0; flex: 1; }
}
</style>
