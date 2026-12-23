(ns frontend.handler.appearance
  "Opt-in appearance customization (neutral theme, fonts, layout).
  Preferences live in localStorage and are applied to <html> as data
  attributes + CSS variables, so changes take effect immediately. Every
  option has a :default value that leaves the stock look untouched."
  (:require [frontend.storage :as storage]))

(def storage-key :ls-appearance-custom)

(def default-prefs
  {:theme :default          ;; :default | :mono
   :accent :graphite        ;; key of `accents`
   :ui-font :default        ;; :default | :inter | :geist | :system
   :content-font :default   ;; :default | :serif
   :font-size :default      ;; :default | px number
   :page-width :default     ;; :default | :narrow | :wide | :full
   :density :default        ;; :default | :compact | :spacious
   :radius :default         ;; :default | :none | :small | :large
   :hide-bullets? false})

;; HSL triples ("H S% L%") for light and dark mode
(def accents
  {:graphite ["0 0% 9%" "0 0% 93%"]
   :blue ["214 60% 45%" "214 70% 66%"]
   :green ["152 45% 34%" "152 40% 56%"]
   :orange ["22 70% 48%" "24 80% 62%"]
   :red ["356 55% 48%" "356 70% 66%"]
   :violet ["258 45% 52%" "258 60% 72%"]})

(def ui-fonts
  {:inter "Inter, system-ui, sans-serif"
   :geist "Geist, \"Geist Sans\", Inter, system-ui, sans-serif"
   :system "system-ui, -apple-system, \"Segoe UI\", Roboto, \"Noto Sans\", sans-serif"})

(def page-widths {:narrow "720px" :wide "1200px" :full "100%"})

(def radii {:none ["0px" "0px" "0rem"]
            :small ["3px" "6px" "0.375rem"]
            :large ["8px" "12px" "0.75rem"]})

(defonce *prefs (atom (merge default-prefs (storage/get storage-key))))

(defn- set-attr! [^js el k v]
  (if (some? v) (.setAttribute el k (str v)) (.removeAttribute el k)))

(defn- set-var! [^js el k v]
  (if (some? v) (.setProperty (.-style el) k v) (.removeProperty (.-style el) k)))

(defn apply!
  "Writes prefs onto document.documentElement."
  ([] (apply! @*prefs))
  ([{:keys [theme accent ui-font content-font font-size page-width density radius hide-bullets?]}]
   (when-let [el (some-> js/document .-documentElement)]
     (let [mono? (= theme :mono)
           [accent-light accent-dark] (when mono? (get accents accent (:graphite accents)))
           [r-low r-medium r-shui] (get radii radius)]
       (set-attr! el "data-lsq-theme" (when mono? "mono"))
       (set-var! el "--lsq-accent-light" accent-light)
       (set-var! el "--lsq-accent-dark" accent-dark)
       (set-var! el "--ls-font-family" (get ui-fonts ui-font))
       (set-attr! el "data-lsq-content-font" (when (= content-font :serif) "serif"))
       (set-var! el "--ls-page-text-size" (when (number? font-size) (str font-size "px")))
       (set-var! el "--ls-main-content-max-width" (get page-widths page-width))
       (set-attr! el "data-lsq-width" (when (contains? page-widths page-width) (name page-width)))
       (set-attr! el "data-lsq-density" (when (#{:compact :spacious} density) (name density)))
       (set-var! el "--ls-border-radius-low" r-low)
       (set-var! el "--ls-border-radius-medium" r-medium)
       (set-var! el "--radius" r-shui)
       (set-attr! el "data-lsq-bullets" (when hide-bullets? "hover"))))))

(defn set-pref!
  [k v]
  (let [prefs (swap! *prefs assoc k v)]
    (storage/set storage-key (into {} (remove (fn [[k' v']] (= v' (get default-prefs k'))) prefs)))
    (apply! prefs)))

(defn reset-prefs!
  []
  (reset! *prefs default-prefs)
  (storage/remove storage-key)
  (apply! default-prefs))
