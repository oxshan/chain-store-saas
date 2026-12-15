import { merchantHttp } from './index'
import type {
  ShopSetupBusinessInfoRequest,
  ShopSetupFulfillmentRequest,
  ShopSetupInventoryModeRequest,
  ShopSetupLogoUploadRequest,
  ShopSetupLogoUploadResponse,
  ShopSetupProgress,
} from '@/types/shopSetup'

const BASE = '/shop-setup'

export const shopSetupApi = {
  progress: () => merchantHttp.get<ShopSetupProgress>(`${BASE}/progress`, { silent: true }),
  updateBusinessInfo: (body: ShopSetupBusinessInfoRequest) =>
    merchantHttp.put<ShopSetupProgress>(`${BASE}/business-info`, body, { silent: true }),
  createLogoUploadUrl: (body: ShopSetupLogoUploadRequest) =>
    merchantHttp.post<ShopSetupLogoUploadResponse>(`${BASE}/logo-upload-url`, body, { silent: true }),
  lockInventoryMode: (body: ShopSetupInventoryModeRequest) =>
    merchantHttp.post<ShopSetupProgress>(`${BASE}/inventory-mode`, body, { silent: true }),
  updateFulfillment: (body: ShopSetupFulfillmentRequest) =>
    merchantHttp.put<ShopSetupProgress>(`${BASE}/fulfillment`, body, { silent: true }),
}
