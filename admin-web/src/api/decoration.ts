import { merchantHttp } from './index'
import type { DecorationImageUploadResponse, HomeConfig, HomeConfigSaveRequest } from '@/types/decoration'

const BASE = '/decoration'

export const decorationApi = {
  getHome: () => merchantHttp.get<HomeConfig>(`${BASE}/home`),
  saveHome: (body: HomeConfigSaveRequest) => merchantHttp.put<HomeConfig>(`${BASE}/home`, body, { silent: true }),
  presignImageUpload: (contentType: string, contentLength: number) =>
    merchantHttp.post<DecorationImageUploadResponse>(
      `${BASE}/images/upload-url`,
      { contentType, contentLength },
      { silent: true },
    ),
}
