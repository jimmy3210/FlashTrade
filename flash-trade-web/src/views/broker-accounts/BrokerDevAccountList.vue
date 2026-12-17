<template>
  <div class="dev-account-page">
    <el-card>
      <template #header>
        <div class="card-header">
          <h2>券商开发者账号</h2>
          <div class="actions">
            <el-button :loading="loading" @click="loadAccounts">刷新</el-button>
            <el-button type="primary" @click="openCreate">新建开发者账号</el-button>
          </div>
        </div>
      </template>

      <el-alert
        class="notice"
        title="App Key 和 App Secret 使用服务端 AES-GCM 加密保存，创建或更新后不会再次显示。"
        description="运行时券商适配器仍使用服务端配置；此处记录仅用于管理和关联。"
        type="info"
        show-icon
        :closable="false"
      />

      <div v-if="loadError" class="load-error">
        <el-alert title="开发者账号加载失败" :description="loadError" type="error" show-icon :closable="false" />
        <el-button type="primary" plain @click="loadAccounts">重试</el-button>
      </div>
      <el-table
        v-else
        v-loading="loading"
        :data="accounts"
        row-key="id"
        stripe
        empty-text="暂无开发者账号"
      >
        <el-table-column prop="id" label="账号 ID" width="100" />
        <el-table-column prop="brokerName" label="券商" min-width="160" />
        <el-table-column label="App Key" min-width="130">
          <template #default="{ row }: { row: DevAccount }">
            {{ row.appKeyConfigured ? '已加密配置' : '未配置' }}
          </template>
        </el-table-column>
        <el-table-column label="App Secret" min-width="130">
          <template #default="{ row }: { row: DevAccount }">
            {{ row.appSecretConfigured ? '已加密配置' : '未配置' }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }: { row: DevAccount }">
            <el-tag :type="row.active ? 'success' : 'info'">{{ row.active ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createdAt" label="创建时间" min-width="180" />
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }: { row: DevAccount }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" :loading="deletingId === row.id" @click="removeAccount(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId === null ? '新建开发者账号' : `编辑开发者账号 #${editingId}`"
      width="min(560px, 94vw)"
      destroy-on-close
      @closed="resetForm"
    >
      <el-alert
        v-if="editingId !== null"
        class="dialog-notice"
        title="凭据留空表示不修改；已有凭据不会回显。"
        type="info"
        show-icon
        :closable="false"
      />
      <el-form :model="form" label-width="120px">
        <el-form-item v-if="editingId === null" label="券商" required>
          <el-select v-model="form.brokerId" placeholder="请选择券商" class="full-width" :loading="brokersLoading">
            <el-option
              v-for="broker in brokers"
              :key="broker.id"
              :label="broker.brokerName"
              :value="broker.id"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="App Key" :required="editingId === null">
          <el-input
            v-model="form.appKey"
            type="password"
            show-password
            autocomplete="new-password"
            :placeholder="editingId === null ? '请输入 App Key' : '留空表示不修改'"
          />
        </el-form-item>
        <el-form-item label="App Secret" :required="editingId === null">
          <el-input
            v-model="form.appSecret"
            type="password"
            show-password
            autocomplete="new-password"
            :placeholder="editingId === null ? '请输入 App Secret' : '留空表示不修改'"
          />
        </el-form-item>
        <el-form-item v-if="editingId !== null" label="账号状态">
          <el-switch v-model="form.active" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import request from '@/utils/request'

interface BrokerOption {
  id: number
  brokerCode: string
  brokerName: string
  active: boolean
}

interface DevAccount {
  id: number
  brokerId: number
  brokerCode: string
  brokerName: string
  active: boolean
  appKeyConfigured: boolean
  appSecretConfigured: boolean
  createdAt: string | null
  updatedAt: string | null
}

const accounts = ref<DevAccount[]>([])
const brokers = ref<BrokerOption[]>([])
const loading = ref(false)
const brokersLoading = ref(false)
const saving = ref(false)
const deletingId = ref<number | null>(null)
const loadError = ref('')
const dialogVisible = ref(false)
const editingId = ref<number | null>(null)
const form = ref({
  brokerId: null as number | null,
  appKey: '',
  appSecret: '',
  active: true
})

const loadAccounts = async () => {
  loading.value = true
  loadError.value = ''
  try {
    const result = await request.get<DevAccount[]>('/admin/broker-dev-accounts?includeInactive=true')
    if (!Array.isArray(result)) throw new Error('服务器返回的开发者账号列表格式无效')
    accounts.value = result
  } catch (error) {
    loadError.value = String(error)
  } finally {
    loading.value = false
  }
}

const loadBrokers = async () => {
  brokersLoading.value = true
  try {
    const result = await request.get<BrokerOption[]>('/admin/broker-dev-accounts/brokers')
    if (!Array.isArray(result)) throw new Error('服务器返回的券商列表格式无效')
    brokers.value = result
  } catch (error) {
    brokers.value = []
    ElMessage.error(`加载券商列表失败：${String(error)}`)
  } finally {
    brokersLoading.value = false
  }
}

const openCreate = async () => {
  editingId.value = null
  form.value = { brokerId: null, appKey: '', appSecret: '', active: true }
  await loadBrokers()
  if (brokers.value.length) dialogVisible.value = true
}

const openEdit = (account: DevAccount) => {
  editingId.value = account.id
  form.value = { brokerId: account.brokerId, appKey: '', appSecret: '', active: account.active }
  dialogVisible.value = true
}

const resetForm = () => {
  form.value = { brokerId: null, appKey: '', appSecret: '', active: true }
}

const save = async () => {
  if (saving.value) return
  const isCreate = editingId.value === null
  if (isCreate && (!form.value.brokerId || !form.value.appKey.trim() || !form.value.appSecret.trim())) {
    ElMessage.warning('请选择券商并填写 App Key 和 App Secret')
    return
  }
  if (!isCreate && !form.value.appKey.trim() && !form.value.appSecret.trim()
      && accounts.value.find(account => account.id === editingId.value)?.active === form.value.active) {
    ElMessage.warning('请修改账号状态或至少填写一个需要更新的凭据')
    return
  }

  saving.value = true
  try {
    if (isCreate) {
      await request.post('/admin/broker-dev-accounts', {
        brokerId: form.value.brokerId,
        appKey: form.value.appKey,
        appSecret: form.value.appSecret
      })
    } else {
      await request.put(`/admin/broker-dev-accounts/${editingId.value}`, {
        active: form.value.active,
        appKey: form.value.appKey,
        appSecret: form.value.appSecret
      })
    }
    ElMessage.success(isCreate ? '开发者账号已创建' : '开发者账号已更新')
    dialogVisible.value = false
    await loadAccounts()
  } catch (error) {
    ElMessage.warning(`保存请求结果未确认，请刷新列表核对：${String(error)}`)
  } finally {
    saving.value = false
  }
}

const removeAccount = async (account: DevAccount) => {
  try {
    await ElMessageBox.confirm(
      `确认删除 ${account.brokerName} 的开发者账号 #${account.id}？已关联券商账户时后端会拒绝删除。`,
      '删除开发者账号',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }

  deletingId.value = account.id
  try {
    await request.delete<void>(`/admin/broker-dev-accounts/${account.id}`)
    ElMessage.success('开发者账号已删除')
    await loadAccounts()
  } catch (error) {
    ElMessage.error(`删除未完成：${String(error)}`)
    await loadAccounts()
  } finally {
    deletingId.value = null
  }
}

onMounted(loadAccounts)
</script>

<style scoped>
.dev-account-page {
  min-width: 0;
}

.card-header,
.actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.card-header h2 {
  margin: 0;
  font-size: 18px;
}

.notice,
.dialog-notice {
  margin-bottom: 16px;
}

.full-width {
  width: 100%;
}

.load-error {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 16px;
}

.load-error :deep(.el-alert) {
  flex: 1;
}
</style>
