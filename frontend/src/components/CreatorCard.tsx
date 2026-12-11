import { ExternalLink } from "lucide-react";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Card } from "@/components/ui/card";
import { useI18n } from "@/i18n";

const CREATOR = {
  name: "Dhruva Bhattacharya",
  github: "https://github.com/dhruvaop",
  avatar: "https://github.com/dhruvaop.png",
} as const;

/** Creator attribution (footer). Static trusted constants; external link uses rel=noopener noreferrer. */
export function CreatorCard() {
  const { t } = useI18n();
  return (
    <Card className="flex items-center gap-3 p-4">
      <Avatar>
        <AvatarImage src={CREATOR.avatar} alt={CREATOR.name} referrerPolicy="no-referrer" />
        <AvatarFallback>DB</AvatarFallback>
      </Avatar>
      <div className="min-w-0">
        <p className="text-xs text-muted-foreground">{t.creator}</p>
        <p className="truncate font-semibold">{CREATOR.name}</p>
        <a
          href={CREATOR.github}
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex items-center gap-1 text-sm text-primary underline-offset-4 hover:underline"
        >
          {CREATOR.github.replace("https://", "")}
          <ExternalLink className="size-3" aria-hidden />
        </a>
      </div>
    </Card>
  );
}
