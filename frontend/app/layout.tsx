import type { Metadata } from "next";
import "./styles.css";

export const metadata: Metadata = {
  title: "DAS | チーム開発評価",
  description: "チーム開発総合評価・技術分析システム",
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="ja"><body>{children}</body></html>;
}
