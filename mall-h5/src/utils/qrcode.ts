import QRCode from 'qrcode'

const HEX_COLOR_RE = /^#(?:[0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/

function readTokenHex(tokenName: string): string | undefined {
  if (typeof window === 'undefined' || typeof document === 'undefined') return undefined
  const value = window.getComputedStyle(document.documentElement).getPropertyValue(tokenName).trim()
  return HEX_COLOR_RE.test(value) ? value : undefined
}

/**
 * 纯前端本地生成二维码 SVG 字符串与 Data URL，不发起任何外部网络请求。
 * 适用于 C 端自提订单核销码展示（兼顾浏览器与 jsdom 测试环境）。
 */
export async function generateQrSvg(payload: string, width = 180): Promise<string> {
  const text = payload.trim()
  if (!text) return ''
  const dark = readTokenHex('--text')
  const light = readTokenHex('--card')
  return QRCode.toString(text, {
    type: 'svg',
    width,
    margin: 1,
    errorCorrectionLevel: 'M',
    ...(dark || light ? { color: { ...(dark ? { dark } : {}), ...(light ? { light } : {}) } } : {}),
  })
}

export async function generateQrDataUrl(payload: string, width = 180): Promise<string> {
  const svg = await generateQrSvg(payload, width)
  if (!svg) return ''
  return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`
}
