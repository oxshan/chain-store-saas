import QRCode from 'qrcode'

/**
 * 纯前端本地生成二维码 SVG 字符串与 Data URL，不发起任何外部网络请求。
 * 适用于 C 端自提订单核销码展示（兼顾浏览器与 jsdom 测试环境）。
 */
export async function generateQrSvg(payload: string, width = 180): Promise<string> {
  const text = payload.trim()
  if (!text) return ''
  return QRCode.toString(text, {
    type: 'svg',
    width,
    margin: 1,
    errorCorrectionLevel: 'M',
    color: {
      dark: '#1f2329',
      light: '#ffffff',
    },
  })
}

export async function generateQrDataUrl(payload: string, width = 180): Promise<string> {
  const svg = await generateQrSvg(payload, width)
  if (!svg) return ''
  return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`
}
