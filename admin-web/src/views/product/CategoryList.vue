<script setup lang="ts">
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { ApiError, type ValidationErrors } from '@/api'
import { categoryApi } from '@/api/product'
import type { CategoryRsp } from '@/types/product'

// 商品分类：最多两级，总部与门店共用
const tree = ref<CategoryRsp[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    tree.value = await categoryApi.tree()
  } finally {
    loading.value = false
  }
}

onMounted(load)

const dialog = reactive({ visible: false, saving: false, id: '', error: '' })
const form = reactive({ parentId: '0', name: '', sort: 0 })
const parentOptions = computed(() => tree.value.filter((c) => c.id !== dialog.id))

function openCreate(parentId = '0') {
  Object.assign(dialog, { visible: true, id: '', error: '' })
  Object.assign(form, { parentId, name: '', sort: 0 })
}

function openEdit(category: CategoryRsp) {
  Object.assign(dialog, { visible: true, id: category.id, error: '' })
  Object.assign(form, { parentId: category.parentId, name: category.name, sort: category.sort })
}

async function save() {
  if (!form.name.trim()) {
    dialog.error = '请填写分类名称'
    return
  }
  dialog.saving = true
  dialog.error = ''
  try {
    const body = { parentId: form.parentId, name: form.name.trim(), sort: form.sort }
    if (dialog.id) {
      await categoryApi.update(dialog.id, body)
    } else {
      await categoryApi.create(body)
    }
    dialog.visible = false
    ElMessage.success('已保存')
    await load()
  } catch (e) {
    if (e instanceof ApiError) {
      const errors = (e.data as ValidationErrors | null)?.errors
      dialog.error = errors?.length ? errors[0].message : e.message
    } else {
      throw e
    }
  } finally {
    dialog.saving = false
  }
}

async function remove(category: CategoryRsp) {
  await ElMessageBox.confirm(`确定删除分类「${category.name}」？`, '删除分类', { type: 'warning' })
  await categoryApi.remove(category.id)
  ElMessage.success('已删除')
  await load()
}
</script>

<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2>商品分类</h2>
        <p class="hint">最多两级；总部与各门店共用。有子分类或商品的分类不能删除。</p>
      </div>
      <el-button type="primary" @click="openCreate()">新建一级分类</el-button>
    </div>

    <el-card shadow="never">
      <el-table v-loading="loading" :data="tree" row-key="id" default-expand-all :tree-props="{ children: 'children' }">
        <el-table-column prop="name" label="分类名称" min-width="240" />
        <el-table-column prop="sort" label="排序值" width="100" />
        <el-table-column prop="productCount" label="商品数" width="100" />
        <el-table-column label="操作" width="240">
          <template #default="{ row }">
            <el-button v-if="row.parentId === '0'" link type="primary" @click="openCreate(row.id)">添加子分类</el-button>
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
        <template #empty>还没有分类，先新建一个一级分类</template>
      </el-table>
    </el-card>

    <el-dialog v-model="dialog.visible" :title="dialog.id ? '编辑分类' : '新建分类'" width="420px">
      <el-form label-width="80px" @submit.prevent="save">
        <el-form-item label="上级分类">
          <el-select v-model="form.parentId">
            <el-option label="无（一级分类）" value="0" />
            <el-option v-for="c in parentOptions" :key="c.id" :label="c.name" :value="c.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.name" maxlength="32" show-word-limit />
        </el-form-item>
        <el-form-item label="排序值">
          <el-input-number v-model="form.sort" :min="0" :max="999999" />
          <span class="hint inline">小的在前</span>
        </el-form-item>
        <el-alert v-if="dialog.error" type="error" :closable="false" :title="dialog.error" />
      </el-form>
      <template #footer>
        <el-button @click="dialog.visible = false">取消</el-button>
        <el-button type="primary" :loading="dialog.saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.page-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  margin-bottom: 16px;
}
h2 {
  margin: 0 0 4px;
  font-size: 18px;
}
.hint {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.hint.inline {
  margin-left: 8px;
}
</style>
