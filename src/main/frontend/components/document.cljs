(ns frontend.components.document
  "Per-page document layout: cover image, outline (TOC) of headings and the
  page-menu actions that toggle the document properties."
  (:require [clojure.string :as string]
            [frontend.components.template-library :as template-library]
            [frontend.context.i18n :refer [t]]
            [frontend.db.hooks :as db-hooks]
            [frontend.handler.notification :as notification]
            [frontend.handler.property :as property-handler]
            [frontend.handler.route :as route-handler]
            [frontend.state :as state]
            [frontend.util :as util]
            [io.factorhouse.hsx.core :as hsx]
            [logseq.shui.hooks :as hooks]
            [logseq.shui.ui :as shui]))

(defn document-page?
  [page]
  (true? (:logseq.property/document-mode? page)))

(defn full-width?
  [page]
  (true? (:logseq.property/document-full-width? page)))

(defn cover-url
  [page]
  (let [v (:logseq.property/cover page)]
    (when (and (string? v) (not (string/blank? v))) v)))

(defn- toggle-property!
  [page property-id]
  (property-handler/set-block-property! (:block/uuid page) property-id
                                        (if (true? (get page property-id)) nil true)))

(hsx/defc cover-dialog
  [page]
  (let [[value set-value!] (hooks/use-state (or (cover-url page) ""))
        save! (fn [v]
                (property-handler/set-block-property!
                 (:block/uuid page) :logseq.property/cover
                 (when-not (string/blank? v) (string/trim v)))
                (shui/dialog-close!))]
    [:div.flex.flex-col.gap-3.p-1
     [:h3.text-base.font-medium (t :page.document/cover-title)]
     [:p.text-sm.opacity-70 (t :page.document/cover-desc)]
     (shui/input {:auto-focus true
                  :value value
                  :placeholder (t :page.document/cover-placeholder)
                  :on-change #(set-value! (util/evalue %))
                  :on-key-down #(when (= "Enter" (.-key %)) (save! value))})
     [:div.flex.justify-end.gap-2
      (when (cover-url page)
        (shui/button {:variant :ghost :size :sm :on-click #(save! "")}
                     (t :page.document/cover-remove)))
      (shui/button {:size :sm :on-click #(save! value)} (t :ui/save))]]))

(defn toggle-document-mode!
  [page]
  (let [doc? (document-page? page)]
    (toggle-property! page :logseq.property/document-mode?)
    (notification/show! (t (if doc? :page.document/switched-outline :page.document/switched-document))
                        :success)))

(defn open-cover-dialog!
  [page]
  (shui/dialog-open! (fn [] (cover-dialog page)) {:class "w-auto max-w-md"}))

(defn- menu-item
  [icon title f]
  {:title title
   :icon (shui/tabler-icon icon {:size 15 :class "opacity-70 mr-1"})
   :options {:on-click f}})

(defn page-menu-items
  "Layout section appended to the page menu."
  [page]
  (let [doc? (document-page? page)]
    [{:hr true}
     (menu-item (if doc? "list-tree" "file-text")
                (t (if doc? :page.document/disable :page.document/enable))
                #(toggle-document-mode! page))
     (when doc?
       (menu-item "arrows-horizontal"
                  (t (if (full-width? page) :page.document/normal-width :page.document/full-width))
                  #(toggle-property! page :logseq.property/document-full-width?)))
     (menu-item "photo" (t :page.document/set-cover) #(open-cover-dialog! page))
     (when doc?
       (menu-item "printer" (t :page.document/print) #(state/pub-event! [:page/print-document])))
     (menu-item "template" (t :template-library/save-page) #(template-library/save-page-as-template! page))
     {:hr true}]))

(hsx/defc layout-switch
  "Always-visible Outline / Document segmented switch next to the page title."
  [page]
  (let [doc? (document-page? page)]
    [:div.ls-layout-switch
     [:button {:class (when-not doc? "is-active")
               :title (t :page.document/outline-label)
               :on-click #(when doc? (toggle-document-mode! page))}
      (shui/tabler-icon "list-tree" {:size 14})
      [:span (t :page.document/outline-label)]]
     [:button {:class (when doc? "is-active")
               :title (t :page.document/document-label)
               :on-click #(when-not doc? (toggle-document-mode! page))}
      (shui/tabler-icon "file-text" {:size 14})
      [:span (t :page.document/document-label)]]]))

(hsx/defc cover
  [page]
  (when-let [url (cover-url page)]
    [:div.ls-document-cover
     [:img {:src url :alt "" :draggable false}]]))

(defn- heading-level
  [block]
  (let [h (:logseq.property/heading block)
        title (or (:block/title block) "")]
    (cond
      (number? h) h
      :else (when-let [[_ hashes] (re-find #"^(#{1,6})\s" title)]
              (count hashes)))))

(defn- heading-text
  [block]
  (-> (or (:block/title block) "")
      (string/replace #"^#{1,6}\s+" "")
      (string/split-lines)
      first))

(defn- scroll-to-block!
  [block-uuid]
  (if-let [el (js/document.querySelector (str ".ls-page-blocks [blockid=\"" block-uuid "\"]"))]
    (.scrollIntoView el #js {:behavior "smooth" :block "start"})
    (route-handler/redirect-to-page! block-uuid)))

(hsx/defc toc
  "Outline of the page's top-level heading blocks."
  [page]
  (let [child-uuids (db-hooks/use-children (:block/uuid page))
        blocks (db-hooks/use-blocks (or child-uuids []))
        headings (keep (fn [b] (when-let [level (heading-level b)]
                                 {:uuid (:block/uuid b) :level level :text (heading-text b)}))
                       blocks)]
    (when (seq headings)
      [:nav.ls-document-toc
       [:div.ls-document-toc-title (t :page.document/toc)]
       [:ul
        (for [{:keys [uuid level text]} headings]
          [:li {:key (str uuid)
                :style {:padding-left (str (* 12 (dec (min level 4))) "px")}}
           [:a {:on-click #(scroll-to-block! uuid)} text]])]])))
