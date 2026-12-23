/** 金额显示：小于 1 元时最多保留四位（去掉末尾多余的 0，至少两位），免得小额费用都显示成 ¥0.00 */
export function money(n: number | string | null | undefined): string {
  const v = Number(n ?? 0)
  return `¥${v >= 1 || v === 0 ? v.toFixed(2) : v.toFixed(4).replace(/0{1,2}$/, '')}`
}
