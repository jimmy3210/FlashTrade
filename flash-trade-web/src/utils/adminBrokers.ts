import request from '@/utils/request'

export const loadAdminBrokers = async (): Promise<string[]> => {
  const result = await request.get<unknown>('/admin/brokers/configs')
  if (!Array.isArray(result)) {
    throw new Error('服务器返回的券商列表格式无效')
  }

  const brokers: string[] = []
  for (const item of result) {
    if (typeof item !== 'object'
        || item === null
        || !('brokerName' in item)
        || typeof item.brokerName !== 'string'
        || !item.brokerName.trim()) {
      throw new Error('服务器返回的券商记录格式无效')
    }

    const brokerName = item.brokerName.trim().toUpperCase()
    if (!brokers.includes(brokerName)) brokers.push(brokerName)
  }

  if (brokers.length === 0) {
    throw new Error('服务器未返回可选择的券商')
  }
  return brokers
}
