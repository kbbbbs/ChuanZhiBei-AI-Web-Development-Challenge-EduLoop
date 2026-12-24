import { expect } from '@playwright/test'

export async function selectLibrary(page, label) {
  await expect(page.locator('main .assessment-tabs')).toHaveCount(0)
  const bar = page.locator('.app-topbar')
  if (await bar.locator('.menu-button').count()) await bar.locator('.menu-button').click()
  else await bar.getByRole('button', { name: '题库与试卷', exact: true }).click()
  const menu = page.locator('#workspace-panel')
  await expect(menu.getByRole('link')).not.toHaveCount(0)
  await expect(menu.locator('[aria-current=page]')).toHaveCount(1)
  await menu.getByRole('link', { name: label, exact: true }).press('Enter')
  await expect(menu).toBeHidden()
}
