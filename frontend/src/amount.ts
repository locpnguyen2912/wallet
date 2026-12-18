// nexxo-fp: 0b20cfe7
const validAmount = /^(?:\d+|\d{1,3}(?:,\d{3})+)(?:\.\d{1,2})?$/

export function parseCents(value: string): number {
  if (value.length > 16 || !validAmount.test(value)) return NaN
  const [whole, fraction = ""] = value.replaceAll(",", "").split(".")
  return Number(whole + fraction.padEnd(2, "0"))
}

export function formatInput(value: string, caret: number, inputType: string) {
  if (value.length > 16) return
  // Only strip separators from trusted edits or correctly grouped pasted amounts.
  if (value.includes(",") && !inputType.startsWith("delete") && inputType !== "insertText"
      && !validAmount.test(value)) return
  const raw = value.replaceAll(",", "")
  if (!/^\d*(?:\.\d{0,2})?$/.test(raw)) return
  const [whole, fraction] = raw.split(".")
  const grouped = whole.replace(/\B(?=(\d{3})+(?!\d))/g, ",")
  const text = grouped + (fraction === undefined ? "" : "." + fraction)
  let remaining = value.slice(0, caret).replaceAll(",", "").length
  let position = 0
  while (remaining > 0 && position < text.length) {
    if (text[position++] !== ",") remaining--
  }
  if (inputType === "deleteContentForward" && text[position] === ",") position++
  return { text, position }
}
