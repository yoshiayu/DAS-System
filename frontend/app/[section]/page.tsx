import { notFound } from "next/navigation";
import { Application } from "../application";
import { sections,type Section } from "../sections";

export const dynamicParams=false;
export function generateStaticParams() {
  return sections.filter(section=>section!=="dashboard").map(section=>({section}));
}

export default async function SectionPage({params}:{params:Promise<{section:string}>}) {
  const {section}=await params;
  const known=sections.find(value=>value===section);
  if (!known) notFound();
  return <Application initialPage={known as Section}/>;
}
