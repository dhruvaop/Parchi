import type { InputHTMLAttributes } from "react";
import { Input } from "@/components/ui/input";
import { useI18n } from "@/i18n";

type Props = InputHTMLAttributes<HTMLInputElement> & { label: string; hint?: string; optional?: boolean; error?: string | null };

export function Field({ label, hint, optional, error, id, ...rest }: Props) {
  const { t } = useI18n();
  const fieldId = id ?? `f-${rest.name}`;
  return (
    <div className="space-y-1.5">
      <label htmlFor={fieldId} className="text-sm font-semibold">
        {label}
        {optional && <span className="ml-1 font-normal text-muted-foreground">({t.optionalLabel})</span>}
      </label>
      <Input id={fieldId} {...rest} />
      {hint && <p className="text-xs leading-relaxed text-muted-foreground">{hint}</p>}
      {error && <p role="alert" className="text-xs font-semibold text-stop-fg">{error}</p>}
    </div>
  );
}
