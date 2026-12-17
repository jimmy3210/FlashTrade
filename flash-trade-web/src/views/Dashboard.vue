<template>
  <div class="dashboard-container">
    <!-- 侧边栏 -->
    <aside class="sidebar">
      <div class="sidebar-header">
        <div class="sidebar-brand">
          <h2 class="logo">管理控制台</h2>
          <p class="logged-in-user">
            当前登录：<strong>{{ currentSessionUsername }}</strong>
          </p>
        </div>
        <button class="logout-btn" :disabled="logoutLoading" @click="logout">
          {{ logoutLoading ? '正在退出…' : '退出' }}
        </button>
      </div>
      <nav class="sidebar-nav" aria-label="管理导航">
        <ul class="nav-list">
          <li v-for="section in navSections" :key="section.id" class="nav-section">
            <button
              type="button"
              class="nav-section-toggle"
              :aria-controls="`nav-${section.id}`"
              :aria-expanded="!collapsedSections[section.id]"
              @click="toggleSection(section.id)"
            >
              <span>{{ section.label }}</span>
              <span
                class="nav-chevron"
                :class="{ 'is-expanded': !collapsedSections[section.id] }"
                aria-hidden="true"
              >
                ⌄
              </span>
            </button>
            <ul
              :id="`nav-${section.id}`"
              v-show="!collapsedSections[section.id]"
              class="nav-sublist"
            >
              <li v-for="item in section.items" :key="item.to">
                <router-link :to="item.to" class="nav-link">{{ item.label }}</router-link>
              </li>
            </ul>
          </li>
        </ul>
      </nav>
    </aside>

    <!-- 主内容 -->
    <main class="main-content">
      <header class="main-header">
        <h1>{{ pageTitle }}</h1>
      </header>
      <section class="content">
        <router-view />
      </section>
    </main>
  </div>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from "vue";
import { useRouter, useRoute } from "vue-router";
import { ElMessage } from "element-plus";
import { currentSessionUsername, revokeCurrentSession } from "@/utils/session";

const router = useRouter();
const route = useRoute();
const logoutLoading = ref(false);

const navSections = [
  {
    id: "workspace",
    label: "工作台",
    items: [{ to: "/dashboard/overview", label: "运营概览" }]
  },
  {
    id: "trading",
    label: "交易管理",
    items: [
      { to: "/dashboard/positions", label: "在仓管理" },
      { to: "/dashboard/orders", label: "订单管理" }
    ]
  },
  {
    id: "organization",
    label: "用户与组织",
    items: [
      { to: "/dashboard/users", label: "用户管理" },
      { to: "/dashboard/companies", label: "公司管理" },
      { to: "/dashboard/notifications", label: "消息通知" }
    ]
  },
  {
    id: "brokers",
    label: "券商与账户",
    items: [
      { to: "/dashboard/broker-accounts", label: "券商账户" },
      { to: "/dashboard/user-broker-binding", label: "账户绑定" },
      { to: "/dashboard/broker-dev-accounts", label: "开发者账号" }
    ]
  },
  {
    id: "risk-audit",
    label: "风控与审计",
    items: [
      { to: "/dashboard/risk", label: "账户风控" },
      { to: "/dashboard/audit-logs", label: "审计日志" },
      { to: "/dashboard/log-retention", label: "日志保留策略" }
    ]
  }
];

const sectionForPath = (path: string) =>
  navSections.find((section) =>
    section.items.some((item) => path === item.to || path.startsWith(`${item.to}/`))
  );
const collapsedSections = reactive<Record<string, boolean>>(
  Object.fromEntries(navSections.map((section) => [section.id, false]))
);

const toggleSection = (sectionId: string) => {
  collapsedSections[sectionId] = !collapsedSections[sectionId];
};

watch(
  () => route.path,
  (path) => {
    const activeSection = sectionForPath(path);
    if (activeSection) collapsedSections[activeSection.id] = false;
  }
);

// 页面标题
const pageTitle = computed(() => route.meta.title || "管理控制台");

// Logout
const logout = async () => {
  if (logoutLoading.value) return;
  logoutLoading.value = true;
  let revokeFailed = false;
  try {
    await revokeCurrentSession();
  } catch {
    revokeFailed = true;
  } finally {
    logoutLoading.value = false;
  }

  if (revokeFailed) {
    ElMessage.warning("本地登录状态已清除，但服务端撤销未确认；请确认网络正常后重新登录。");
  } else {
    ElMessage.success("已安全退出");
  }
  await router.replace("/login");
};
</script>

<style scoped>
/* 整体布局 */
.dashboard-container {
  display: flex;
  min-height: 100vh;
  font-family: "Segoe UI", Tahoma, Geneva, Verdana, sans-serif;
}

/* 侧边栏 */
.sidebar {
  width: 240px;
  background: #2c3e50;
  color: #fff;
  padding: 20px;
  display: flex;
  flex-direction: column;
}

.sidebar-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 24px;
}

.sidebar-brand {
  min-width: 0;
}

.logged-in-user {
  margin: 8px 0 0;
  color: #dce5ed;
  font-size: 13px;
  line-height: 1.4;
  overflow-wrap: anywhere;
}

.sidebar-nav {
  flex: 1;
  min-height: 0;
  overflow-x: hidden;
  overflow-y: auto;
}

.sidebar .logo {
  margin: 0;
  font-size: 22px;
  font-weight: bold;
}

.logout-btn {
  flex-shrink: 0;
  padding: 5px 10px;
  background-color: #e74c3c;
  border: none;
  border-radius: 4px;
  color: white;
  cursor: pointer;
  font-size: 12px;
  transition: background 0.3s;
}
.logout-btn:disabled {
  cursor: not-allowed;
  opacity: 0.65;
}
.logout-btn:hover {
  background-color: #c0392b;
}

.nav-list {
  list-style: none;
  padding: 0;
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.nav-section {
  margin: 0;
}

.nav-section-toggle {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  padding: 10px 12px;
  border: 0;
  border-radius: 6px;
  color: #dce5ed;
  background: transparent;
  font: inherit;
  font-weight: 600;
  text-align: left;
  cursor: pointer;
  transition: background 0.3s, color 0.3s;
}

.nav-section-toggle:hover {
  background: #34495e;
  color: #fff;
}

.nav-section-toggle:focus-visible {
  outline: 2px solid #42b883;
  outline-offset: 2px;
}

.nav-chevron {
  transition: transform 0.2s ease;
}

.nav-chevron.is-expanded {
  transform: rotate(180deg);
}

.nav-sublist {
  list-style: none;
  margin: 4px 0 0;
  padding: 0 0 0 12px;
}

.nav-sublist li {
  margin: 0 0 4px;
}

.nav-link {
  display: block;
  padding: 9px 12px;
  color: #fff;
  text-decoration: none;
  border-radius: 6px;
  transition: background 0.3s, color 0.3s;
}
.nav-link:hover {
  background: #34495e;
}
.nav-link.router-link-active {
  background: #42b883;
  color: #fff;
  font-weight: bold;
}

/* 主内容 */
.main-content {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  background: #f5f6fa;
  display: flex;
  flex-direction: column;
}

.main-header {
  background: #fff;
  padding: 20px 30px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
}

.main-header h1 {
  margin: 0;
  font-size: 20px;
  color: #333;
}

/* 内容区域 */
.content {
  flex: 1;
  padding: 30px;
}

/* 统一卡片样式 */
.card {
  background: #fff;
  border-radius: 10px;
  padding: 20px;
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.05);
  margin-bottom: 20px;
}

/* 表格统一样式 */
.table {
  width: 100%;
  border-collapse: collapse;
}

.table th, .table td {
  padding: 12px 15px;
  border-bottom: 1px solid #eee;
  text-align: left;
}

.table th {
  background: #f0f0f0;
  font-weight: 600;
}

.table tr:hover {
  background: #f9f9f9;
}

.btn {
  padding: 6px 12px;
  border: none;
  border-radius: 5px;
  cursor: pointer;
  color: #fff;
  background-color: #42b883;
  transition: background 0.3s;
}
.btn:hover {
  background-color: #369b6f;
}

@media (max-width: 760px) {
  .dashboard-container {
    flex-direction: column;
  }

  .sidebar {
    width: auto;
    padding: 12px 16px;
  }

  .sidebar-header {
    align-items: flex-start;
    margin-bottom: 12px;
  }

  .sidebar-nav {
    flex: none;
    overflow: visible;
  }

  .sidebar .logo {
    font-size: 20px;
  }

  .nav-list {
    flex-direction: column;
    gap: 4px;
    margin: 0;
    overflow: visible;
    padding: 0;
  }

  .nav-list > li {
    position: static;
    flex: none;
    margin: 0;
  }

  .nav-section-toggle {
    width: 100%;
    padding: 8px 10px;
  }

  .nav-sublist {
    position: static;
    min-width: 0;
    margin: 4px 0 2px;
    padding: 0 0 0 12px;
    border: 0;
    background: transparent;
    box-shadow: none;
  }

  .nav-link {
    padding: 9px 12px;
    white-space: nowrap;
  }

  .main-header {
    padding: 16px;
  }

  .content {
    padding: 16px;
  }
}
</style>
