import { Button } from '@/components/ui/button'
import { Field } from './field'

/** A sentence about a meal, and a button to send it. */
export function Words(props: {
  label: string
  example: string
  action: string
  busy: boolean
  text: string
  onText: (text: string) => void
  onSend: () => void
}) {
  return (
    <form
      noValidate
      className="flex flex-wrap items-end gap-3"
      onSubmit={(event) => {
        event.preventDefault()
        if (props.text.trim().length > 1) props.onSend()
      }}
    >
      <Field
        className="min-w-60 flex-1"
        label={props.label}
        placeholder={props.example}
        maxLength={500}
        value={props.text}
        onChange={(event) => {
          props.onText(event.target.value)
        }}
      />
      <Button type="submit" variant="outline" disabled={props.busy || props.text.trim().length < 2}>
        {props.action}
      </Button>
    </form>
  )
}
