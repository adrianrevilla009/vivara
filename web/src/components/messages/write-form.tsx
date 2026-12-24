import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { useWrite } from '@/api/chat'
import { Button } from '@/components/ui/button'
import { WordsField } from '@/components/words-field'

const LONGEST = 2000

export function WriteForm({ id, last }: { id: string; last: number }) {
  const { t } = useTranslation()
  const [text, setText] = useState('')
  const { mutate } = useWrite(id)
  const send = () => {
    const words = text.trim()
    if (!words) return
    mutate({ text: words, key: crypto.randomUUID(), after: last })
    setText('')
  }
  return (
    <form
      className="grid gap-2"
      onSubmit={(event) => {
        event.preventDefault()
        send()
      }}
    >
      <WordsField
        label={t('conversation.field')}
        maxLength={LONGEST}
        value={text}
        onChange={(event) => {
          setText(event.target.value)
        }}
        onKeyDown={(event) => {
          // While characters are composed, as in Japanese, Enter chooses one of them.
          if (event.key !== 'Enter' || event.shiftKey || event.nativeEvent.isComposing) return
          event.preventDefault()
          send()
        }}
      />
      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-muted-foreground text-xs">{t('conversation.hint')}</p>
        <Button type="submit">{t('conversation.send')}</Button>
      </div>
    </form>
  )
}
