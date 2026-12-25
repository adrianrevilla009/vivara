import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useAuth } from 'react-oidc-context'
import { ApiError } from '@/api/client'
import { useStopPush } from '@/api/notification'
import { useCollect, useDeleteAccount } from '@/api/your-data'
import { PageHeading } from '@/components/layout/page-heading'
import { Problem } from '@/components/load-error'
import { Field, focusWrong } from '@/components/nutrition/field'
import { Button } from '@/components/ui/button'
import { Card, CardContent } from '@/components/ui/card'
import { saveFile } from '@/lib/save-file'

/** Takes everything along, or leaves for good. */
export function YourDataPage() {
  const { t } = useTranslation()
  const remove = useDeleteAccount()
  if (remove.isSuccess) return <Gone />
  return (
    <>
      <PageHeading title={t('yourData.title')} text={t('yourData.text')} />
      <div className="grid max-w-2xl gap-6">
        <Download />
        <DeleteAccount remove={remove} />
      </div>
    </>
  )
}

function Download() {
  const { t } = useTranslation()
  const collect = useCollect()
  const missing = collect.data?.missing ?? []
  const parts = missing.map((part) => t(`yourData.parts.${part}`)).join(', ')
  return (
    <Card>
      <CardContent className="grid justify-items-start gap-3">
        <h2 className="font-semibold">{t('yourData.download.title')}</h2>
        <p className="text-muted-foreground text-sm">{t('yourData.download.text')}</p>
        <Button
          disabled={collect.isPending}
          onClick={() => {
            collect.mutate(undefined, {
              onSuccess: (all) => {
                const name = `vivara-${all.exportedAt.slice(0, 10)}.json`
                saveFile(name, 'application/json', JSON.stringify(all, null, 2))
              },
            })
          }}
        >
          {t(collect.isPending ? 'yourData.download.busy' : 'yourData.download.action')}
        </Button>
        <p role="status" className="text-sm empty:hidden">
          {collect.isSuccess && missing.length === 0 && t('yourData.download.done')}
        </p>
        {missing.length > 0 && (
          <p role="alert" className="text-destructive text-sm">
            {t('yourData.download.missing', { parts })}
          </p>
        )}
      </CardContent>
    </Card>
  )
}

function DeleteAccount({ remove }: { remove: ReturnType<typeof useDeleteAccount> }) {
  const { t, i18n } = useTranslation()
  const auth = useAuth()
  const stopPush = useStopPush()
  const [typed, setTyped] = useState('')
  const [wrong, setWrong] = useState(false)
  const word = t('yourData.delete.word')
  const { error } = remove
  const signInAgain = error instanceof ApiError && error.problem?.code === 'identity.login-too-old'

  const submit = async () => {
    setWrong(typed.trim() !== word)
    if (typed.trim() !== word) return
    // As when signing out: this browser gets no more messages of the person.
    await remove.mutateAsync().then(stopPush, () => undefined)
  }
  return (
    <Card>
      <CardContent>
        <form
          noValidate
          aria-label={t('yourData.delete.title')}
          className="grid justify-items-start gap-3"
          onSubmit={(event) => {
            event.preventDefault()
            focusWrong(event.currentTarget)
            void submit()
          }}
        >
          <h2 className="font-semibold">{t('yourData.delete.title')}</h2>
          <p className="text-sm">{t('yourData.delete.text')}</p>
          <p className="text-muted-foreground text-sm">{t('yourData.delete.admin')}</p>
          <p className="text-muted-foreground text-sm">{t('yourData.delete.kept')}</p>
          <Field
            label={t('yourData.delete.field', { word })}
            value={typed}
            error={wrong ? t('yourData.delete.wrong', { word }) : undefined}
            onChange={(event) => {
              setTyped(event.target.value)
            }}
          />
          <Problem error={error} />
          {signInAgain ? (
            <Button
              type="button"
              onClick={() =>
                void auth.signinRedirect({
                  state: '/your-data',
                  prompt: 'login',
                  ui_locales: i18n.language,
                })
              }
            >
              {t('yourData.delete.again')}
            </Button>
          ) : (
            <Button type="submit" variant="outline" disabled={remove.isPending}>
              {t(remove.isPending ? 'yourData.delete.busy' : 'yourData.delete.action')}
            </Button>
          )}
        </form>
      </CardContent>
    </Card>
  )
}

function Gone() {
  const { t } = useTranslation()
  const auth = useAuth()
  return (
    <>
      <PageHeading title={t('yourData.delete.gone')} text={t('yourData.delete.goneText')} />
      <Button onClick={() => void auth.removeUser()}>{t('yourData.delete.close')}</Button>
    </>
  )
}
