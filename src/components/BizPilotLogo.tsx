interface BizPilotLogoProps {
  className?: string;
}

export function BizPilotLogo({ className }: BizPilotLogoProps) {
  return (
    <span className={className ? `brand-lockup ${className}` : 'brand-lockup'}>
      <svg
        className="brand-mark"
        width="28"
        height="28"
        viewBox="0 0 32 32"
        fill="none"
        aria-hidden="true"
      >
        <rect width="32" height="32" rx="8" fill="#5850FF" />
        <path
          d="M10 8.5h8.2L22 12.3v11.2a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 10 23.5v-15Z"
          fill="#FFFFFF"
        />
        <path d="M18.2 8.5v3.8H22l-3.8-3.8Z" fill="#C7C3FF" />
        <path
          d="M13 16.5h6M13 19.75h4"
          stroke="#5850FF"
          strokeWidth="1.8"
          strokeLinecap="round"
        />
      </svg>
      <span className="brand-wordmark">BizPilot</span>
    </span>
  );
}
