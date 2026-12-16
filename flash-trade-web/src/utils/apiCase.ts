const toApiKey = (key: string): string => {
    if (key !== 'username' && !/[a-z0-9][A-Z]/.test(key)) return key
    const snakeCase = key.replace(/([a-z0-9])([A-Z])/g, '$1_$2').toLowerCase()
    return snakeCase.replace(/(^|_)username$/, '$1user_name')
}

const toClientKey = (key: string): string => {
    const camelCase = key.replace(/_([a-z0-9])/g, (_, character: string) =>
        character.toUpperCase()
    )
    if (camelCase === 'userName') return 'username'
    return camelCase.replace(/UserName/g, 'Username')
}

const transformKeys = (
    value: unknown,
    convertKey: (key: string) => string,
    normalizeFieldValue: boolean
): unknown => {
    if (Array.isArray(value)) {
        return value.map(item => transformKeys(item, convertKey, normalizeFieldValue))
    }

    if (typeof value !== 'object' || value === null) return value

    const prototype = Object.getPrototypeOf(value)
    if (prototype !== Object.prototype && prototype !== null) return value

    return Object.fromEntries(
        Object.entries(value).map(([key, child]) => [
            convertKey(key),
            normalizeFieldValue && key === 'field' && typeof child === 'string'
                ? toClientKey(child)
                : transformKeys(child, convertKey, normalizeFieldValue)
        ])
    )
}

export const toApiCase = <T>(value: T): T =>
    transformKeys(value, toApiKey, false) as T

export const fromApiCase = <T>(value: T): T =>
    transformKeys(value, toClientKey, true) as T
