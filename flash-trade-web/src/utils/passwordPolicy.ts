export const validatePasswordPolicy = (
  password: string,
  identities: readonly (string | null | undefined)[] = []
): string | null => {
  if (!password) return '密码不能为空'
  if (password.length < 12 || password.length > 100) {
    return '密码长度须在 12~100 字符之间'
  }
  if (!/[a-z]/.test(password)) return '密码须包含小写字母'
  if (!/[A-Z]/.test(password)) return '密码须至少包含一个大写字母'
  if (!/\d/.test(password)) return '密码须包含数字'
  if (!/[^A-Za-z0-9\s]/.test(password)) return '密码须包含特殊字符'
  const normalizedPassword = password.toLowerCase()
  if (identities.some(identity => {
    const trimmedIdentity = identity?.trim()
    if (!trimmedIdentity) return false
    const normalizedIdentity = trimmedIdentity.toLowerCase()
    return normalizedPassword === normalizedIdentity ||
      (trimmedIdentity.length >= 4 && normalizedPassword.includes(normalizedIdentity))
  })) {
    return '密码不能与用户名或登录 ID 相同；长度至少 4 位的完整用户名或登录 ID 不能出现在密码中'
  }
  return null
}

export const passwordPolicyHint =
  '密码需至少 12 位，包含小写字母、至少一个大写字母、数字和特殊字符；不能与用户名或登录 ID 相同，长度至少 4 位的完整用户名或登录 ID 不能出现在密码中；推荐 12~36 位。'
