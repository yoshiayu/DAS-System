import type { ComponentProps } from "react";
import { Slot } from "@radix-ui/react-slot";
import { cva, type VariantProps } from "class-variance-authority";
import { clsx } from "clsx";
import { twMerge } from "tailwind-merge";

const buttonVariants=cva("button",{
  variants:{variant:{default:"primary",outline:"secondary"},size:{default:"",sm:"small"}},
  defaultVariants:{variant:"default",size:"default"},
});

type ButtonProps=ComponentProps<"button">&VariantProps<typeof buttonVariants>&{asChild?:boolean};

export function Button({className,variant,size,asChild=false,...props}:ButtonProps) {
  const Component=asChild?Slot:"button";
  return <Component data-slot="button" className={twMerge(clsx(buttonVariants({variant,size}),className))} {...props}/>;
}
