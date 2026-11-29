export const getErrorMessage = (error: unknown, fallback: string): string => {
  if (error instanceof Error && error.message) return error.message
  if (typeof error === 'string' && error) return error
  if (typeof error === 'object' && error !== null && 'message' in error
      && typeof error.message === 'string' && error.message) {
    return error.message
  }
  if (typeof error === 'object' && error !== null && 'code' in error
      && typeof error.code === 'string' && error.code) {
    return error.code
  }
  return fallback
}
