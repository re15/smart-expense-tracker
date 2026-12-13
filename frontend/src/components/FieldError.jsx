export default function FieldError({ error, field }) {
  const message = error?.fieldErrors?.[field];
  return message ? <span className="field-error">{message}</span> : null;
}
