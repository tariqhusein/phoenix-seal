{{/*
Shared labels and selector helpers for PhoenixSeal services.
The service name is passed in because every resource is named per service.
*/}}
{{- define "phoenix-seal.name" -}}
{{- default .root.Chart.Name .root.Values.nameOverride | trunc 63 | trimSuffix "-" -}}
{{- end -}}

{{- define "phoenix-seal.fullname" -}}
{{- $name := include "phoenix-seal.name" . -}}
{{- if contains $name .root.Release.Name -}}
{{- .root.Release.Name | trunc 63 | trimSuffix "-" -}}
{{- else -}}
{{- printf "%s-%s" .root.Release.Name $name | trunc 63 | trimSuffix "-" -}}
{{- end -}}
{{- end -}}

{{- define "phoenix-seal.selectorLabels" -}}
app.kubernetes.io/name: {{ .service }}
app.kubernetes.io/part-of: phoenix-seal
{{- end }}

{{- define "phoenix-seal.labels" -}}
{{ include "phoenix-seal.selectorLabels" (dict "service" .service) }}
app.kubernetes.io/managed-by: {{ .root.Release.Service }}
app.kubernetes.io/instance: {{ .root.Release.Name }}
helm.sh/chart: {{ .root.Chart.Name }}-{{ .root.Chart.Version }}
{{- end }}
