export function ReceiptCharacter() {
  return (
    <span className="receipt-character" aria-hidden="true">
      <svg
        className="receipt-svg"
        viewBox="0 0 64 74"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
      >
        <defs>
          <filter
            id="receipt-paper-shadow"
            x="4"
            y="3"
            width="56"
            height="64"
            filterUnits="userSpaceOnUse"
            colorInterpolationFilters="sRGB"
          >
            <feDropShadow
              dx="0"
              dy="4"
              stdDeviation="3.8"
              floodColor="#141432"
              floodOpacity="0.16"
            />
          </filter>
        </defs>

        {/* Grounded subtle shadow */}
        <ellipse cx="32" cy="68.5" rx="18" ry="3.2" fill="#141432" fillOpacity="0.12" />

        {/* Receipt body with folded top-right corner and serrated bottom */}
        <g filter="url(#receipt-paper-shadow)">
          <path
            d="M13 11C13 8.79086 14.7909 7 17 7H40L51 18V56.5L47.2 53.5L43.4 56.5L39.6 53.5L35.8 56.5L32 53.5L28.2 56.5L24.4 53.5L20.6 56.5L16.8 53.5L13 56.5V11Z"
            fill="#FFFFFF"
          />
          <path
            d="M13 11C13 8.79086 14.7909 7 17 7H40L51 18V56.5L47.2 53.5L43.4 56.5L39.6 53.5L35.8 56.5L32 53.5L28.2 56.5L24.4 53.5L20.6 56.5L16.8 53.5L13 56.5V11Z"
            stroke="#C2BDF6"
            strokeWidth="1.6"
            strokeLinejoin="round"
          />
        </g>

        {/* Folded corner flap */}
        <path
          d="M40 7V15C40 16.6569 41.3431 18 43 18H51L40 7Z"
          fill="#DAD6FF"
        />
        <path
          d="M40 7V15C40 16.6569 41.3431 18 43 18H51"
          stroke="#ACA6F2"
          strokeWidth="1.3"
          strokeLinecap="round"
          strokeLinejoin="round"
        />

        {/* Two ink eyes */}
        <rect x="23" y="25" width="4.4" height="6.4" rx="2.2" fill="#141418" />
        <rect x="35.6" y="25" width="4.4" height="6.4" rx="2.2" fill="#141418" />
        <circle cx="24.5" cy="27" r="0.9" fill="#FFFFFF" />
        <circle cx="37.1" cy="27" r="0.9" fill="#FFFFFF" />

        {/* Subtle receipt ledger lines */}
        <path
          d="M21 38.5H43"
          stroke="#E8E7F6"
          strokeWidth="2.4"
          strokeLinecap="round"
        />
        <path
          d="M21 44.5H35.5"
          stroke="#ECEBF8"
          strokeWidth="2.4"
          strokeLinecap="round"
        />
      </svg>
    </span>
  );
}
